package pl.llp.aircasting.bluetooth.transport.ble

import co.touchlab.kermit.Logger
import com.juul.kable.Advertisement
import com.juul.kable.Characteristic
import com.juul.kable.Peripheral
import com.juul.kable.Scanner
import com.juul.kable.State
import com.juul.kable.WriteType
import com.juul.kable.characteristicOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import pl.llp.aircasting.bluetooth.AirBeamConnection
import pl.llp.aircasting.bluetooth.AirBeamConnector
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.ConfigResult
import pl.llp.aircasting.bluetooth.ConnectResult
import pl.llp.aircasting.bluetooth.ConnectionStatus
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.FailureReason
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.SessionConfig
import pl.llp.aircasting.bluetooth.Transport
import pl.llp.aircasting.bluetooth.detection.airBeamFrom
import pl.llp.aircasting.bluetooth.normalizeAirBeamName
import pl.llp.aircasting.bluetooth.protocol.AirBeamProtocol
import pl.llp.aircasting.bluetooth.protocol.AirBeamProtocol.MiniV2.CommandResponse
import pl.llp.aircasting.bluetooth.storage.StorageEvent
import pl.llp.aircasting.bluetooth.storage.StoragePacket
import pl.llp.aircasting.bluetooth.storage.toStorageEvents
import pl.llp.aircasting.bluetooth.transport.accumulateDistinct
import pl.llp.aircasting.bluetooth.v2_firmware_specific.DeviceReportedState
import pl.llp.aircasting.bluetooth.v2_firmware_specific.awaitFixedStart
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.filterIsInstance

private val SCAN_TIMEOUT_DURATION = 10.seconds
private val CONNECT_TIMEOUT_DURATION = 30.seconds
private val STATUS_SETTLE_TIMEOUT = 5.seconds
private val DOWNLOAD_IDLE_TIMEOUT = 30.seconds
/** How long a phase-closing message is held back. Legacy `V2BleSyncOrchestrator.POST_READY_DRAIN_MS`. */
private val MARKER_LAG = 250.milliseconds

/** Legacy `SyncableAirBeamConfigurator.MAX_MTU`: one ASCII measurement line per notification. */
private const val V1_MTU = 517
/** Legacy `AirBeamMiniV2Configurator`: fits a 244-byte sync chunk. */
private const val V2_MTU = 247

/** Kable's identifier is already a String on Android and a Uuid on iOS, so only Android calls this redundant. */
@Suppress("REDUNDANT_CALL_OF_CONVERSION_METHOD")
private val Advertisement.id: String get() = identifier.toString()

class BleAirBeamConnector() : AirBeamConnector {
  override val supportedTransports = setOf(Transport.BLE)

  override fun scan() = Scanner().advertisements
    .mapNotNull { advertisement ->
      airBeamFrom(advertisement.name, advertisement.uuids)?.let { airbeamDevice ->
        DiscoveredAirBeam(
          DeviceId(advertisement.id),
          normalizeAirBeamName(advertisement.name ?: ""),
          airbeamDevice
        )
      }
    }
    .accumulateDistinct()

  override suspend fun connect(target: DiscoveredAirBeam): ConnectResult {
    val advertisement = try {
      withTimeoutOrNull(SCAN_TIMEOUT_DURATION) {
        Scanner().advertisements.first { it.id == target.id.value }
      } ?: return ConnectResult.Failed(FailureReason.NoDeviceFound)
    } catch (cancel: CancellationException) {
      throw cancel
    } catch (_: Exception) {
      return ConnectResult.Failed(FailureReason.RadioOrPermissionMissing)
    }

    val requestedMtu = if (target.device is AirBeamDevice.Mini.V2) V2_MTU else V1_MTU
    val peripheral = Peripheral(advertisement) {
      onServicesDiscovered { requestMtuIfSupported(requestedMtu) }
    }
    // Cancelled by Kable the moment this link ends — everything per-link runs in it.
    val linkScope = try {
      withTimeout(CONNECT_TIMEOUT_DURATION) { peripheral.connect() }
    } catch (_: TimeoutCancellationException) {
      peripheral.release()
      return ConnectResult.Failed(FailureReason.LinkTimeout)
    } catch (cancel: CancellationException) {
      peripheral.release()
      throw cancel
    } catch (_: Exception) {
      peripheral.release()
      return ConnectResult.Failed(FailureReason.LinkTimeout)
    }

    return try {
      val negotiatedMtu = peripheral.maximumWriteValueLengthForType(WriteType.WithoutResponse) + 3
      Logger.withTag("BleConnection").i { "${target.device} MTU $negotiatedMtu" }
      val downloading = MutableStateFlow(false)
      val readings = peripheral.readings(target.device, linkScope, downloading)
      val battery = peripheral.batteryLevels(target.device)
      val deviceState = if (target.device is AirBeamDevice.Mini.V2) settleV2(peripheral, linkScope) else null
      ConnectResult.Connected(BleConnection(peripheral, target.device, readings, battery, deviceState, downloading, negotiatedMtu))
    } catch (cancel: CancellationException) {
      peripheral.release()
      throw cancel
    } catch (_: Exception) {
      peripheral.release()
      ConnectResult.Failed(FailureReason.HandshakeFailed)
    }
  }

  /** V2 reports its state on connect; it decides what the app does next (new / continue / sync). */
  private suspend fun settleV2(peripheral: Peripheral, linkScope: CoroutineScope): StateFlow<DeviceReportedState>? {
    // Kept subscribed for the life of the link, so a command's reply is never missed.
    val log = Logger.withTag("BleConnection")
    peripheral.observe(AirBeamGatt.MiniV2.response).logFailures().launchIn(linkScope)
    // The firmware notifies its state ~300 ms after connecting, usually before discovery and our
    // subscription are done. It keeps the value, so statusFrames() also reads it (legacy reads it too).
    // Status repeats after every measurement; distinct, so only a change is logged.
    val states = peripheral.statusFrames().mapNotNull { DeviceReportedState.from(it) }
      .distinctUntilChanged()
      .onEach { log.i { "V2 state: $it" } }
    // stateIn (suspend overload) subscribes, then suspends until the first frame — that IS the settle.
    val deviceState = withTimeoutOrNull(STATUS_SETTLE_TIMEOUT) { states.stateIn(linkScope) }
    if (deviceState == null && peripheral.state.value !is State.Connected) error("V2 dropped while settling")
    if (deviceState == null) log.w { "V2 reported no state within $STATUS_SETTLE_TIMEOUT" }
    return deviceState
  }
}

/**
 * Subscribes every measurement characteristic of [device] and buffers what arrives until the
 * reader collects it. Closes when the link ends.
 */
private fun Peripheral.readings(device: AirBeamDevice, linkScope: CoroutineScope, downloading: StateFlow<Boolean>): Flow<SensorReading> {
  val received = Channel<SensorReading>(Channel.UNLIMITED)
  val log = Logger.withTag("BleConnection")
  linkScope.coroutineContext.job.invokeOnCompletion { received.close() }
  readingSources(device).forEach { (characteristic, parse) ->
    observe(characteristic)
      .onEach { bytes ->
        // V2 frames are binary; AB3 / Mini V1 send ASCII measurement lines.
        if (characteristic === AirBeamGatt.MiniV2.sync && downloading.value) return@onEach
        log.v { if (device is AirBeamDevice.Mini.V2) bytes.toHexString() else bytes.decodeToString().trimEnd() }
        parse(bytes).forEach { received.trySend(it) }
      }
      .logFailures()
      .launchIn(linkScope)
  }
  return received.receiveAsFlow()
}

/**
 * V2's Status: its current value, then every update. The firmware notifies it ~300 ms after connect,
 * usually before we've subscribed. It keeps the value, so a read always returns it (legacy
 * `AirBeamMiniV2Configurator.initialize`). A failed read doesn't end the updates.
 */
private fun Peripheral.statusFrames(): Flow<ByteArray> = merge(
  flow { emit(read(AirBeamGatt.MiniV2.status)) }.logFailures(),
  observe(AirBeamGatt.MiniV2.status),
)

/** Legacy: Mini V1 on its own characteristic (`AirBeamMiniConfigurator`), V2 in every Status. */
private fun Peripheral.batteryLevels(device: AirBeamDevice): Flow<Int> = when (device) {
  AirBeamDevice.Mini.V1 -> observe(AirBeamGatt.Standard.battery)
    .mapNotNull { AirBeamProtocol.Standard.parseBatteryLevel(it.decodeToString()) }
  // The read gives the level at once; the firmware then re-notifies Status after every measurement.
  AirBeamDevice.Mini.V2 -> statusFrames()
    .mapNotNull { AirBeamProtocol.MiniV2.parseBatteryLevel(it) }
  AirBeamDevice.AirBeam3, AirBeamDevice.AirBeam2 -> emptyFlow()
}.logFailures()

private fun readingSources(device: AirBeamDevice): List<Pair<Characteristic, (ByteArray) -> List<SensorReading>>> {
  val line = { bytes: ByteArray -> listOfNotNull(AirBeamProtocol.Standard.parseReading(bytes.decodeToString())) }
  return when (device) {
    // Legacy AirBeam3Configurator.measurementsCharacteristicUUIDs
    AirBeamDevice.AirBeam3 -> with(AirBeamGatt.Standard) { listOf(temperatureF, humidity, PM1, PM2_5, PM10) }
      .map { it to line }
    // Legacy AirBeamMiniConfigurator (its battery characteristic carries no readings)
    AirBeamDevice.Mini.V1 -> with(AirBeamGatt.Standard) { listOf(PM1, PM2_5) }.map { it to line }
    AirBeamDevice.Mini.V2 -> listOf(
      AirBeamGatt.MiniV2.measurement to AirBeamProtocol.MiniV2::parseMeasurement,
      AirBeamGatt.MiniV2.sync to AirBeamProtocol.MiniV2::parseSyncChunk,
    )
    AirBeamDevice.AirBeam2 -> emptyList()
  }
}

private class BleConnection(
  private val peripheral: Peripheral,
  override val device: AirBeamDevice,
  override val readings: Flow<SensorReading>,
  override val battery: Flow<Int>,
  override val deviceState: StateFlow<DeviceReportedState>?,
  private val downloading: MutableStateFlow<Boolean>,
  override val mtu: Int,
) : AirBeamConnection {
  private val _status = MutableStateFlow(ConnectionStatus.Ready)
  override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()
  private val log = Logger.withTag("BleConnection")

  init {
    // peripheral.scope, not the link scope: Kable cancels the latter on the very drop we watch for.
    peripheral.scope.launch {
      peripheral.state.first { it is State.Disconnected }
      if (_status.compareAndSet(ConnectionStatus.Ready, ConnectionStatus.DisconnectedUnexpectedly)) {
        log.w { "$device disconnected unexpectedly" }
      }
    }
  }

  override suspend fun configure(config: SessionConfig): ConfigResult {
    log.i { "Configuring $device with $config" }
    return guarded {
      when (device) {
        AirBeamDevice.AirBeam3, AirBeamDevice.Mini.V1 -> oldSetup(config)
        AirBeamDevice.Mini.V2 -> miniV2Setup(config)
        AirBeamDevice.AirBeam2 -> ConfigResult.UnknownFailure // classic serial, never over BLE
      }
    }
  }

  /**
   * Legacy `reconnectMobileSession()`: V1 devices get mobile mode again; a V2 keeps running its
   * session through the drop, so it gets the time and — if it paused — `ContinueSession`.
   */
  override suspend fun resumeMobileSession(config: SessionConfig.Mobile): ConfigResult = guarded {
    when (device) {
      AirBeamDevice.AirBeam3, AirBeamDevice.Mini.V1 -> oldSetup(config)
      AirBeamDevice.Mini.V2 -> {
        sendV2Command(AirBeamProtocol.MiniV2.timeSyncCommand())
        when (deviceState?.value) {
          is DeviceReportedState.HasSavedSession ->
            sendV2AndAwait(AirBeamProtocol.MiniV2.continueSessionCommand(), 10.seconds)
          // Running: sync + live data already flow. Idle / unknown: legacy logs and carries on.
          else -> ConfigResult.Success
        }
      }
      AirBeamDevice.AirBeam2 -> ConfigResult.UnknownFailure
    }
  }

  /**
   * Legacy `StopRecordingEvent` -> `discardSession()`: a Mini V2 otherwise keeps recording and
   * streams the backlog on the next connect. V1 devices stop with the link; nothing to send.
   */
  override suspend fun endSession() {
    if (device != AirBeamDevice.Mini.V2) return
    guarded {
      sendV2Command(AirBeamProtocol.MiniV2.discardSessionCommand())
      ConfigResult.Success
    }
  }

  override suspend fun discardSavedSession(): Boolean = device == AirBeamDevice.Mini.V2 &&
    guarded { sendV2AndAwait(AirBeamProtocol.MiniV2.discardSessionCommand(), 5.seconds) } == ConfigResult.Success

  override fun downloadStorage(): Flow<StorageEvent> = when (device) {
    AirBeamDevice.AirBeam3, AirBeamDevice.Mini.V1 -> v1StoragePackets()
    AirBeamDevice.Mini.V2 -> v2StoragePackets()
    AirBeamDevice.AirBeam2 -> return super.downloadStorage()
  }.toStorageEvents(device, DOWNLOAD_IDLE_TIMEOUT)

  override suspend fun clearStorage(): Boolean = when (device) {
    AirBeamDevice.AirBeam3, AirBeamDevice.Mini.V1 -> guarded {
      sendCommand(AirBeamProtocol.Standard.clearMemoryCommand())
      ConfigResult.Success
    } == ConfigResult.Success
    // Mini V2 wipes its storage itself when it sends Ready.
    AirBeamDevice.Mini.V2 -> true
    AirBeamDevice.AirBeam2 -> false
  }

  /**
   * Headers and the end marker come on `ffde`, lines on `ffdf`. Two observations can deliver out
   * of order, so each `ffde` message waits [MARKER_LAG]: lines sent before it get in first, and a
   * header still leads its own lines, which the firmware sends ~1 s later.
   */
  private fun v1StoragePackets() = storagePackets(
    sources = listOf(
      { onSubscribed ->
        peripheral.observe(AirBeamGatt.Standard.config, onSubscribed)
          .map { delay(MARKER_LAG); StoragePacket.V1Metadata(it.decodeToString()) }
      },
      { onSubscribed ->
        peripheral.observe(AirBeamGatt.Standard.sdSync, onSubscribed).map { StoragePacket.V1Lines(it.decodeToString()) }
      },
    ),
    trigger = { sendCommand(AirBeamProtocol.Standard.startSyncCommand()) },
  )

  /** `Ready` waits [MARKER_LAG] too, so the last Sync chunks land before it (legacy does the same). */
  private fun v2StoragePackets() = storagePackets(
    sources = listOf(
      { ready ->
        peripheral.observe(AirBeamGatt.MiniV2.status).onStart { ready() }
          .map { AirBeamProtocol.MiniV2.StatusNotification.parse(it) }
          .filterIsInstance<AirBeamProtocol.MiniV2.StatusNotification.ReadyToSync>()
          .map { StoragePacket.V2Size(it.fileSize) }
      },
      { ready ->
        peripheral.observe(AirBeamGatt.MiniV2.response).onStart { ready() }
          .mapNotNull { CommandResponse.parse(it) }
          .onEach { if (it == CommandResponse.Ready) delay(MARKER_LAG) }
          .map { StoragePacket.V2Response(it) }
      },
      { ready ->
        peripheral.observe(AirBeamGatt.MiniV2.sync).onStart { ready() }
          .onEach { log.v { "Storage chunk ${it.toHexString()}" } }
          .map { StoragePacket.V2Chunk(it) }
      },
    ),
    trigger = { sendV2Command(AirBeamProtocol.MiniV2.startBleSyncCommand()) },
  )
    .onStart { downloading.value = true }
    .onCompletion { downloading.value = false }

  /**
   * Relays [sources] into one stream. [trigger] goes out once every source is subscribed, so the
   * first reply can't slip past; the stream ends with the link.
   */
  private fun storagePackets(
    sources: List<(onSubscribed: suspend () -> Unit) -> Flow<StoragePacket>>,
    trigger: suspend () -> Unit,
  ): Flow<StoragePacket> = channelFlow {
    val subscribed = sources.map { source ->
      CompletableDeferred<Unit>().also { live ->
        launch(start = CoroutineStart.UNDISPATCHED) { source { live.complete(Unit) }.collect { send(it) } }
      }
    }
    subscribed.awaitAll()
    trigger()
    status.first { it != ConnectionStatus.Ready }
    coroutineContext.cancelChildren()
  }

  override suspend fun disconnect() {
    _status.compareAndSet(ConnectionStatus.Ready, ConnectionStatus.Disconnected)
    peripheral.release()
  }

  private suspend fun guarded(block: suspend () -> ConfigResult): ConfigResult = try {
    block()
  } catch (cancel: CancellationException) {
    throw cancel
  } catch (e: Exception) {
    log.e(e) { "Configuration failed for $device" }
    ConfigResult.UnknownFailure
  }

  private suspend fun oldSetup(config: SessionConfig): ConfigResult {
    sendCommand(AirBeamProtocol.Standard.setTimeCommand())
    sendCommand(AirBeamProtocol.Standard.setUuidCommand(config.uuid))
    when (config) {
      is SessionConfig.Mobile -> {
        config.location?.let { sendCommand(AirBeamProtocol.Standard.setLocationCommand(it.latitude, it.longitude)) }
        sendCommand(AirBeamProtocol.Standard.startMobileCommand())
      }
      is SessionConfig.FixedWiFi -> {
        sendCommand(AirBeamProtocol.Standard.setAuthCommand(config.authToken))
        sendCommand(AirBeamProtocol.Standard.setLocationCommand(config.latitude, config.longitude))
        sendCommand(AirBeamProtocol.Standard.startFixedCommand(config.ssid, config.password, config.zoneOffset))
      }
      is SessionConfig.FixedCellular -> {
        sendCommand(AirBeamProtocol.Standard.setAuthCommand(config.authToken))
        sendCommand(AirBeamProtocol.Standard.setLocationCommand(config.latitude, config.longitude))
        sendCommand(AirBeamProtocol.Standard.startFixedCellCommand())
      }
    }
    return ConfigResult.Success
  }

  private suspend fun miniV2Setup(config: SessionConfig): ConfigResult {
    // 1. Time Sync (Prerequisite - 0x15 + 8-byte LE timestamp)
    sendV2Command(AirBeamProtocol.MiniV2.timeSyncCommand())

    // 2. Configure Session
    return when (config) {
      is SessionConfig.Mobile ->
        sendV2AndAwait(
          AirBeamProtocol.MiniV2.mobileSessionConfigCommand(config.uuid, config.interval.inWholeSeconds.toInt()),
          10.seconds,
        )
      // Legacy AirBeamMiniV2Configurator.configure(): clear the saved session (the device answers
      // Ready) before a fixed 0x13. Anything worth keeping was synced or given up before this:
      // RecordingViewModel.makeRoom.
      // WiFi fails -> Nack(0x05); first measurement POSTed -> Ready; see awaitFixedStart.
      is SessionConfig.FixedWiFi -> {
        val discarded = sendV2AndAwait(AirBeamProtocol.MiniV2.discardSessionCommand(), 5.seconds)
        if (discarded != ConfigResult.Success) return discarded
        sendV2AndAwaitFixedStart(
          AirBeamProtocol.MiniV2.fixedWifiSessionConfigCommand(
            uuid = config.uuid,
            authToken = config.authToken,
            ssid = config.ssid,
            password = config.password,
            pm1Index = config.pm1Index,
            pm25Index = config.pm25Index,
          ),
        )
      }

      is SessionConfig.FixedCellular -> {
        log.e { "Mini V2 does not support FixedCellular configuration" }
        ConfigResult.BadConfigFailure
      }
    }
  }

  /**
   * Sends [command] and waits for the device's verdict. Listening starts before the write, so a
   * fast reply can't slip past. No verdict within [timeout] counts as success, as before.
   */
  private suspend fun sendV2AndAwait(command: ByteArray, timeout: Duration): ConfigResult = coroutineScope {
    val verdict = async(start = CoroutineStart.UNDISPATCHED) {
      withTimeoutOrNull(timeout) {
        peripheral.observe(AirBeamGatt.MiniV2.response)
          .mapNotNull { CommandResponse.parse(it) }
          .first { it !is CommandResponse.Ack }
      }
    }
    sendV2Command(command)
    when (val response = verdict.await()) {
      is CommandResponse.Nack -> {
        log.e { "Mini V2 rejected command 0x${command[0].toString(16)}: ${response.errorCode}" }
        mapNackToConfigResult(response.errorCode)
      }
      else -> ConfigResult.Success
    }
  }

  /** Like [sendV2AndAwait], but silence is a failure: a fixed start must prove its first upload. */
  private suspend fun sendV2AndAwaitFixedStart(command: ByteArray): ConfigResult = coroutineScope {
    val verdict = async(start = CoroutineStart.UNDISPATCHED) {
      awaitFixedStart(peripheral.observe(AirBeamGatt.MiniV2.response).mapNotNull { CommandResponse.parse(it) })
    }
    sendV2Command(command)
    verdict.await().also { if (it != ConfigResult.Success) log.e { "Mini V2 fixed start failed: $it" } }
  }

  private fun mapNackToConfigResult(errorCode: AirBeamProtocol.MiniV2.NackErrorCode): ConfigResult {
    return when (errorCode) {
      AirBeamProtocol.MiniV2.NackErrorCode.InvalidConfig -> ConfigResult.BadConfigFailure
      AirBeamProtocol.MiniV2.NackErrorCode.InvalidWifiCredentials -> ConfigResult.WifiPassFailure
      AirBeamProtocol.MiniV2.NackErrorCode.StorageHasMeasurements -> ConfigResult.NotSyncedFailure
      else -> ConfigResult.UnknownFailure
    }
  }

  private suspend fun sendV2Command(command: ByteArray) {
    peripheral.write(AirBeamGatt.MiniV2.command, command, WriteType.WithResponse)
    delay(100.milliseconds)
  }

  private suspend fun sendCommand(command: ByteArray) {
    peripheral.write(AirBeamGatt.Standard.config, command, WriteType.WithResponse)
    delay(500.milliseconds) //give time to AirBeam to process the command as in the old app
  }
}

/** A failed observation (missing characteristic, link dropping) ends that one subscription, not the app. */
private fun <T> Flow<T>.logFailures() = catch { Logger.withTag("BleConnection").w(it) { "Observation ended" } }

/** Disconnects and disposes: a Kable [Peripheral] holds its own scope until [Peripheral.close]. */
private suspend fun Peripheral.release() {
  try {
    disconnect()
  } catch (_: Exception) {
  }
  close()
}


object AirBeamGatt {
  // AB3 and Mini V1 share the same protocol/characteristics
  object Standard {
    private const val BASE = "-0000-1000-8000-00805f9b34fb"
    val service = Uuid.parse("0000ffdd$BASE")
    val config = characteristicOf(service, Uuid.parse("0000ffde$BASE"))
    val sdSync = characteristicOf(service, Uuid.parse("0000ffdf$BASE"))
    val temperatureC = characteristicOf(service, Uuid.parse("0000ffe0$BASE"))
    val temperatureF = characteristicOf(service, Uuid.parse("0000ffe1$BASE"))
    val humidity = characteristicOf(service, Uuid.parse("0000ffe3$BASE"))
    val PM1 = characteristicOf(service, Uuid.parse("0000ffe4$BASE"))
    val PM2_5 = characteristicOf(service, Uuid.parse("0000ffe5$BASE"))
    val PM10 = characteristicOf(service, Uuid.parse("0000ffe6$BASE"))
    /** Mini V1 only. */
    val battery = characteristicOf(service, Uuid.parse("0000ffe7$BASE"))
  }

  object MiniV2 {
    private const val BASE = "-4b3c-8e9a-1f2d3c4b5a60"
    val service = Uuid.parse("a0e1f000-0001$BASE")
    val status = characteristicOf(service, Uuid.parse("a0e1f000-0002$BASE"))
    val command = characteristicOf(service, Uuid.parse("a0e1f000-0003$BASE"))
    val response = characteristicOf(service, Uuid.parse("a0e1f000-0004$BASE"))
    val measurement = characteristicOf(service, Uuid.parse("a0e1f000-0005$BASE"))
    val sync = characteristicOf(service, Uuid.parse("a0e1f000-0006$BASE"))
  }
}
