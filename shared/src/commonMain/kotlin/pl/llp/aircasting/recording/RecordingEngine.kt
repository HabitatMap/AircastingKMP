package pl.llp.aircasting.recording

import co.touchlab.kermit.Logger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.ConfigResult
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.SessionConfig
import pl.llp.aircasting.bluetooth.hardwareId
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.session.Measurement
import pl.llp.aircasting.domain.session.MeasurementRepository
import pl.llp.aircasting.domain.session.MeasurementStreamRepository
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** What the user typed on the record screens. */
data class NewSessionDetails(val name: String, val tags: List<String>)

/**
 * Turns an [AirBeamLink] into a stored mobile session. Talks to the link only; never uploads —
 * the upload loop picks sessions up from the database.
 */
@OptIn(ExperimentalUuidApi::class)
class RecordingEngine(
  private val link: AirBeamLink,
  private val sessions: SessionRepository,
  private val streams: MeasurementStreamRepository,
  private val measurements: MeasurementRepository,
  private val location: PhoneLocation,
  private val host: BackgroundSessionHost,
  private val clock: Clock,
  private val timeZone: TimeZone,
) {
  private val log = Logger.withTag("RecordingEngine")

  /** [since]: the start, floored to the whole second a device stamps; anything older isn't ours. */
  private class Active(
    val uuid: String,
    val device: AirBeamDevice,
    val streamIds: Map<StreamSpec, Long>,
    val since: Instant,
    val interval: Duration,
  ) {
    /** Null until the first reading is saved. */
    var newestSaved: Instant? = null
    /** What it was to replay after the last reconnect; kept once [activeSync] considers that done. */
    var replay: ActiveSync? = null
  }

  /** Readings that arrived with no [active] session to go into; see [logDropped]. */
  private class Dropped(val count: Int, val oldest: Instant, val newest: Instant)
  private var dropped: Dropped? = null

  /** The session recording over the link right now; null when there is none. */
  private val active = MutableStateFlow<Active?>(null)

  private val _activeSync = MutableStateFlow<ActiveSync?>(null)
  /**
   * The Active sync under way on the link; null without one. The AirBeam announces neither its start nor its
   * end, so it runs from a reconnect until none of its readings was saved for [ActiveSyncQuiet].
   */
  val activeSync: StateFlow<ActiveSync?> = _activeSync.asStateFlow()

  /**
   * Every write for the active session goes through here, and checks [active] inside it. So once
   * stop / standalone has cleared it, a save or a status change that was already on its way
   * finds nothing to write to — it can't reopen a finished session or land after `end_time`.
   */
  private val writes = Mutex()


  /** Never returns; cancel the calling scope to stop. Launched once for the life of the process. */
  suspend fun run(): Unit = coroutineScope {
    launch { saveReadings() }
    launch { trackLocation() }
    launch { endQuietActiveSync() }
    followLink()
  }

  /** Uuid of the session recording over the link right now; null when there is none. */
  val recordingUuid: Flow<String?> = active.map { it?.uuid }.distinctUntilChanged()

  /** Whether a session is recording over the link right now. */
  val recording: Flow<Boolean> = active.map { it != null }.distinctUntilChanged()

  private suspend fun trackLocation() {
    recording.collectLatest { on -> if (on) location.track() }
  }

  /** Configures the device first and writes nothing unless it answers [ConfigResult.Success]. */
  suspend fun start(
    target: DiscoveredAirBeam,
    details: NewSessionDetails,
    interval: Duration = 1.seconds,
  ): ConfigResult {
    val specs = streamsFor(target.device)
    val uuid = Uuid.random()
    // Before configure: the device stamps from the time sync it gets there, so its first readings
    // may predate a start taken afterwards.
    val startTime = clock.now()
    // Only Mini V2 honours the interval; V1 devices stream every second, so record what they do.
    val effectiveInterval = if (target.device == AirBeamDevice.Mini.V2) interval else 1.seconds
    val result = link.configure(
      SessionConfig.Mobile(uuid, location = location.latest() ?: DEFAULT_LOCATION, interval = effectiveInterval)
    )
    if (result != ConfigResult.Success) return result

    val session = Session(
      uuid = uuid.toString(),
      type = SessionType.MOBILE,
      status = SessionStatus.RECORDING,
      name = details.name,
      tags = details.tags,
      startTime = startTime,
      timeZone = timeZone.id,
      measurementInterval = effectiveInterval,
      deviceId = target.hardwareId,
      deviceModel = target.device.model,
    )
    sessions.insert(session)
    val streamIds = specs.associateWith { streams.findOrCreate(session.uuid, it.sensorName, it.unitSymbol) }
    active.value = Active(
      session.uuid, target.device, streamIds, since = Instant.fromEpochSeconds(startTime.epochSeconds), effectiveInterval,
    )
    host.start()
    log.i { "Recording ${session.uuid} on ${target.name}" }
    return result
  }

  /** Ends the session on the link; the upload loop drains it and calls `/finish`. */
  suspend fun stop() {
    finish(active.value?.uuid ?: return)
  }

  /**
   * Ends [uuid]. If it's the session on the link, the link goes too; a standalone session
   * (the AirBeam left recording on its own) is only closed — whatever is recording now carries on.
   */
  suspend fun finish(uuid: String): Unit = writes.withLock {
    if (active.value?.uuid == uuid) {
      active.value = null
      interruptActiveSync()
      link.endSession()
      link.disconnect()
      host.stop()
    }
    sessions.finish(uuid, clock.now())
    log.i { "$uuid: stopped" }
  }

  /** Drops the link but not [uuid]'s session: the AirBeam keeps recording on its own. No-op for any other session. */
  suspend fun goStandalone(uuid: String) = writes.withLock {
    val session = active.value?.takeIf { it.uuid == uuid } ?: return@withLock
    active.value = null
    interruptActiveSync()
    link.disconnect()
    sessions.updateStatus(session.uuid, SessionStatus.DISCONNECTED)
    host.stop()
    log.i { "${session.uuid}: left recording on the AirBeam alone" }
  }

  /**
   * Saves whatever has arrived by now in one go. Active sync delivers several times faster than one
   * transaction per reading can store (hardware, 2026-12-24), and what still waits is lost with the app.
   */
  private suspend fun saveReadings() = coroutineScope {
    val arrived = link.readings.buffer(Channel.UNLIMITED).produceIn(this)
    for (first in arrived) {
      val batch = buildList {
        add(first)
        while (size < MaxBatch) add(arrived.tryReceive().getOrNull() ?: break)
      }
      writes.withLock { save(batch) }
    }
  }

  private suspend fun save(readings: List<SensorReading>) {
    val session = active.value ?: return readings.forEach(::drop)
    val rows = readings.mapNotNull { rowFor(session, it) }
    if (rows.isEmpty()) return
    measurements.insertRecorded(rows)
    if (session.newestSaved == null) {
      log.i { "${session.uuid}: first reading, ${rows.first().time - session.since} after the start" }
    }
    session.newestSaved = maxOf(session.newestSaved ?: session.since, rows.maxOf { it.time })
    noteReplayed(session, rows)
  }

  /** After a reconnect: from here on, readings older than now are the AirBeam's stored ones. */
  private fun expectReplay(session: Active) {
    if (session.device != AirBeamDevice.Mini.V2) return // the only one that replays
    val until = Instant.fromEpochSeconds(clock.now().epochSeconds) // whole seconds, as the AirBeam stamps
    session.replay = ActiveSync(session.uuid, from = session.newestSaved ?: session.since, until, session.interval)
    _activeSync.value = session.replay
  }

  private fun noteReplayed(session: Active, rows: List<Measurement>) {
    val sync = session.replay ?: return
    val replayed = rows.filter { it.time < sync.until }
    if (replayed.isEmpty() || link.state.value !is LinkState.Connected) return
    session.replay = sync.copy(reached = minOf(sync.reached, replayed.minOf { it.time }), saved = sync.saved + replayed.size)
    _activeSync.value = session.replay
  }

  /** The link or the session is gone before the replay went quiet. No-op without one. */
  private fun interruptActiveSync() {
    _activeSync.getAndUpdate { null }?.let { log.w { "${it.uuid}: Active sync interrupted, ${it.summary}" } }
  }

  private suspend fun endQuietActiveSync() {
    _activeSync.collectLatest { sync ->
      if (sync == null) return@collectLatest
      delay(ActiveSyncQuiet)
      if (_activeSync.compareAndSet(sync, null)) {
        log.i { "${sync.uuid}: Active sync quiet, ${sync.summary}" }
      }
    }
  }

  private fun rowFor(session: Active, reading: SensorReading): Measurement? {
    val streamId = session.streamIds[StreamSpec(reading.sensorName, reading.unitSymbol)]
    if (streamId == null) {
      log.w { "${session.uuid}: no stream for ${reading.sensorName} [${reading.unitSymbol}]; dropped" }
      return null
    }
    val time = reading.measuredAt ?: clock.now()
    if (time < session.since) {
      log.w { "${session.uuid}: reading from $time predates the session (device backlog); dropped" }
      return null
    }
    return Measurement(
      streamId = streamId,
      time = time,
      value = reading.value,
      location = location.latest() ?: DEFAULT_LOCATION,
    )
  }

  private fun drop(reading: SensorReading) {
    val time = reading.measuredAt ?: clock.now()
    val before = dropped
    dropped = if (before == null) Dropped(1, time, time)
    else Dropped(before.count + 1, minOf(before.oldest, time), maxOf(before.newest, time))
  }

  /** One line per connection, when it ends: a line per reading would flood the log. */
  private fun logDropped() {
    dropped?.let { log.w { "No session recording: ${it.count} readings dropped, measured ${it.oldest} to ${it.newest}" } }
    dropped = null
  }

  /** The link reconnects on its own; the session only mirrors whether data can flow. */
  private suspend fun followLink() {
    link.state.collect { state ->
      if (state !is LinkState.Connected) writes.withLock { logDropped() }
      val status = when (state) {
        is LinkState.Connected -> SessionStatus.RECORDING
        is LinkState.Reconnecting, is LinkState.Failed -> SessionStatus.DISCONNECTED
        LinkState.Idle, is LinkState.Connecting -> return@collect
      }
      writes.withLock {
        active.value?.let {
          // Before the status, which brings back "Finish recording".
          if (status == SessionStatus.RECORDING) expectReplay(it) else interruptActiveSync()
          sessions.updateStatus(it.uuid, status)
        }
      }
    }
  }
}

/**
 * Legacy `AirBeamMiniV2Configurator`: no chunk for this long means the AirBeam has replayed everything. On hardware
 * (2026-12-24) the first came 1 s after the reconnect and the rest at most 0.3 s apart.
 */
private val ActiveSyncQuiet = 3.seconds

/** Keeps one transaction short enough for a stop or a status change to get in between. */
private const val MaxBatch = 500

/** Legacy `Session.Location.DEFAULT_LOCATION`: before the phone's first fix of the session. */
internal val DEFAULT_LOCATION = GeoLocation(40.7128, -74.0060)