package pl.llp.aircasting.recording.storage

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.storage.CorruptionGate
import pl.llp.aircasting.bluetooth.storage.DownloadFailure
import pl.llp.aircasting.bluetooth.storage.StorageEvent
import pl.llp.aircasting.bluetooth.storage.StorageStep
import pl.llp.aircasting.bluetooth.storage.V2SyncEstimate
import pl.llp.aircasting.bluetooth.v2_firmware_specific.DeviceReportedState
import pl.llp.aircasting.data.network.upload.FixedStorageUploader
import pl.llp.aircasting.data.network.upload.FixedUploadResult
import pl.llp.aircasting.domain.session.FixedUploadQueue
import pl.llp.aircasting.domain.session.MeasurementRepository
import pl.llp.aircasting.domain.session.MeasurementStreamRepository
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.recording.BackgroundSessionHost
import pl.llp.aircasting.recording.KeepAwake
import pl.llp.aircasting.recording.PhoneLocation
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

sealed interface SyncState {
  data object Idle : SyncState

  /** AirBeam3 / Mini V1: [lines] of the [reportedLines] the firmware announced for [step]. */
  data class DownloadingV1(val step: StorageStep?, val lines: Int, val reportedLines: Int) : SyncState

  /** Mini V2: 0..99 while records stream; [remaining] is the estimate for what is left. */
  data class DownloadingV2(val percent: Int, val remaining: Duration) : SyncState

  data object Uploading : SyncState

  /** [unplug]: AirBeam3 and Mini V1 should be unplugged now (legacy's last wizard step). */
  data class Done(val outcome: SyncOutcome, val unplug: Boolean) : SyncState

  data class Failed(val reason: SyncFailure) : SyncState
}

enum class SyncOutcome {
  /** Everything imported or uploaded, and the device's storage is empty. */
  Cleared,

  /** Too many corrupt lines (`CorruptionGate`): what came through is imported, storage is kept. */
  KeptCorrupted,

  /** Some fixed data is still in the upload queue; the next sync retries it. Storage is kept. */
  UploadPending,

  /** All done, but the clear command could not be sent. */
  NotCleared,

  /** Mini V2 held a session that isn't on the account: deleted, nothing downloaded. */
  Discarded,
}

sealed interface SyncFailure {
  /** Refused: a session records over the link (`03-storage-sync.md` §6). */
  data object SessionRecording : SyncFailure
  data object NotConnected : SyncFailure

  /** Mini V2 holds a session this phone doesn't have: a download would only lose it. */
  data object NotOnPhone : SyncFailure
  data class Download(val reason: DownloadFailure) : SyncFailure
}

/**
 * One storage sync over the connected AirBeam: download and import, corruption gate, fixed upload,
 * clear, disconnect (`docs/airbeam/03-storage-sync.md`). Legacy `SDCardSyncService`,
 * `V2BleSyncOrchestrator`. Changes no session's status unless asked to finish one (decisions 3, 3a).
 */
class StorageSyncer(
  private val link: AirBeamLink,
  private val recording: Flow<Boolean>,
  private val sessions: SessionRepository,
  private val streams: MeasurementStreamRepository,
  private val measurements: MeasurementRepository,
  private val phoneLocation: PhoneLocation,
  private val fixedQueue: FixedUploadQueue,
  private val fixedUploader: FixedStorageUploader,
  private val keepAwake: KeepAwake,
  private val host: BackgroundSessionHost,
  private val savedSession: SavedSessionCheck,
  /** Only for [finish]'s fallback: a session with no readings at all ends now (legacy). */
  private val clock: Clock = Clock.System,
) {
  private val log = Logger.withTag("StorageSync")

  private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
  val state: StateFlow<SyncState> = _state.asStateFlow()

  /** Mini V2 only (§5.3): how long the download should take. Zero for every other device. */
  suspend fun estimate(): Duration {
    val saved = link.deviceState as? DeviceReportedState.HasSavedSession ?: return Duration.ZERO
    // Not on this phone: sync() won't download it, so there is no wait to warn about.
    val session = sessions.find(saved.sessionUuid.toString()) ?: return Duration.ZERO
    return V2SyncEstimate.duration(saved.fileSizeBytes, compactStorage(session))
  }

  /**
   * Runs the whole sync; [state] tells how it went. Always disconnects at the end.
   * [finishing]: the card of Active's "Finish & sync now", finished once its data is in. The
   * Record and Settings entries pass null and change no status (decision 3).
   */
  suspend fun sync(finishing: String? = null) {
    val device = (link.state.value as? LinkState.Connected)?.target?.device
      ?: return fail(SyncFailure.NotConnected)
    if (recording.first()) return fail(SyncFailure.SessionRecording)

    keepAwake.acquire()
    host.start()
    try {
      when (savedSession()) {
        SavedSession.Discarded -> {
          _state.value = SyncState.Done(SyncOutcome.Discarded, unplug = false)
          return
        }
        SavedSession.NotOnPhone -> return fail(SyncFailure.NotOnPhone)
        SavedSession.DiscardFailed -> return fail(SyncFailure.Download(DownloadFailure.Rejected))
        SavedSession.OnPhone, null -> Unit
      }
      val outcome = downloadAndImport(device) ?: return
      if (finishing != null && outcome != SyncOutcome.KeptCorrupted) finish(finishing)
      _state.value = SyncState.Done(outcome, unplug = device !is AirBeamDevice.Mini.V2)
    } finally {
      keepAwake.release()
      withContext(NonCancellable) {
        link.disconnect()
        host.stop()
      }
    }
  }

  /** Legacy `SessionFinisher`: ends at the session's last reading, or now when it has none. */
  private suspend fun finish(uuid: String) {
    val session = sessions.find(uuid)
    if (session == null || session.status == SessionStatus.FINISHED) return log.w { "$uuid: missing or already finished" }
    val last = streams.findBySession(uuid).mapNotNull { measurements.lastTime(it.id) }.maxOrNull()
    sessions.finish(uuid, last ?: clock.now())
  }

  /** Null when the download failed ([state] says why). */
  private suspend fun downloadAndImport(device: AirBeamDevice): SyncOutcome? {
    val gate = CorruptionGate()
    val mobile = MobileStorageImporter(sessions, streams, measurements, phoneLocation)
    val fixed = FixedStorageImporter(sessions, fixedQueue)
    val v2 = (link.deviceState as? DeviceReportedState.HasSavedSession)
      ?.let { saved -> saved.sessionUuid.toString().let { it to sessions.find(it) } }

    var progress = Progress(fileSizeBytes = (link.deviceState as? DeviceReportedState.HasSavedSession)?.fileSizeBytes ?: 0)
    var end: StorageEvent? = null
    _state.value = if (device is AirBeamDevice.Mini.V2) progress.v2(v2?.second) else progress.v1()

    link.downloadStorage().collect { event ->
      gate.observe(event)
      when (event) {
        is StorageEvent.StepStarted -> progress = progress.copy(step = event.step, lines = 0, reportedLines = event.reportedCount)
        is StorageEvent.Record -> {
          if (event.step.isFixed) fixed.import(event.record) else mobile.import(event.record)
          progress = progress.copy(lines = progress.lines + 1)
        }
        is StorageEvent.Corrupt -> progress = progress.copy(lines = progress.lines + 1)
        is StorageEvent.SizeReported -> progress = progress.copy(fileSizeBytes = event.fileSizeBytes)
        is StorageEvent.Readings -> {
          importV2(v2, event.readings, mobile, fixed)
          progress = progress.copy(receivedBytes = progress.receivedBytes + V2SyncEstimate.chunkBytes(event.records))
        }
        StorageEvent.Finished, is StorageEvent.Failed -> end = event
      }
      _state.value = if (device is AirBeamDevice.Mini.V2) progress.v2(v2?.second) else progress.v1()
    }

    val failed = end as? StorageEvent.Failed
    if (failed != null || end == null) {
      fail(SyncFailure.Download(failed?.reason ?: DownloadFailure.LinkLost))
      return null
    }

    _state.value = SyncState.Uploading
    return when {
      gate.failedSteps.isNotEmpty() -> {
        log.w { "Corrupt steps ${gate.failedSteps}; storage kept" }
        uploadFixed()
        SyncOutcome.KeptCorrupted
      }
      !uploadFixed() -> SyncOutcome.UploadPending
      !link.clearStorage() -> SyncOutcome.NotCleared
      else -> SyncOutcome.Cleared
    }
  }

  /**
   * Mini V2 says mobile vs fixed only through the local session's type; a session not on this
   * phone can't be told apart, so its readings are dropped (legacy).
   */
  private suspend fun importV2(
    target: Pair<String, Session?>?,
    readings: List<SensorReading>,
    mobile: MobileStorageImporter,
    fixed: FixedStorageImporter,
  ) {
    val (uuid, session) = target ?: return log.w { "Mini V2 readings without a saved session; dropped" }
    when (session?.type) {
      SessionType.FIXED -> fixed.import(uuid, readings)
      SessionType.MOBILE -> mobile.import(uuid, readings)
      null -> log.w { "$uuid: not on this phone; ${readings.size} Mini V2 readings dropped" }
    }
  }

  /**
   * True when nothing that could still reach the server is left queued. A `NotOnServer` session's
   * readings were dropped, so it doesn't hold the clear back.
   */
  private suspend fun uploadFixed(): Boolean {
    val results = try {
      fixedUploader.uploadAll()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      log.w(e) { "Fixed upload failed; queued for the next sync" }
      return false
    }
    return results.values.all { it == FixedUploadResult.Uploaded || it == FixedUploadResult.NotOnServer }
  }

  private fun fail(reason: SyncFailure) {
    log.w { "Sync failed: $reason" }
    _state.value = SyncState.Failed(reason)
  }

  private data class Progress(
    val step: StorageStep? = null,
    val lines: Int = 0,
    val reportedLines: Int = 0,
    val fileSizeBytes: Long = 0,
    val receivedBytes: Long = 0,
  ) {
    fun v1() = SyncState.DownloadingV1(step, lines, reportedLines)
    fun v2(session: Session?) = SyncState.DownloadingV2(
      percent = V2SyncEstimate.percent(receivedBytes, fileSizeBytes),
      remaining = V2SyncEstimate.duration((fileSizeBytes - receivedBytes).coerceAtLeast(0), compactStorage(session)),
    )
  }
}

/** §5.3: a mobile session under a one-minute interval stores fewer bytes per measurement. */
private fun compactStorage(session: Session?): Boolean =
  session?.type == SessionType.MOBILE && session.measurementInterval < 60.seconds
