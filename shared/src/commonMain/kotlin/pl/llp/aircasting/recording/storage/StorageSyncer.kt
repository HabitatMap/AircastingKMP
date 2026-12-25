package pl.llp.aircasting.recording.storage

import co.touchlab.kermit.Logger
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
  private val activity: SyncActivity = SyncActivity(),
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

    log.i { "Sync started on $device" }
    activity.phase.value = SyncActivity.Starting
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
      when (val end = downloadAndReport(device)) {
        is SyncState.Failed -> fail(end.reason)
        is SyncState.Done -> {
          if (finishing != null && end.outcome != SyncOutcome.KeptCorrupted) finish(finishing)
          _state.value = end
        }
      }
    } finally {
      keepAwake.release()
      withContext(NonCancellable) {
        link.disconnect()
        host.stop()
      }
      activity.phase.value = SyncActivity.Off
    }
  }

  /** Legacy `SessionFinisher`: ends at the session's last reading, or now when it has none. */
  private suspend fun finish(uuid: String) {
    val session = sessions.find(uuid)
    if (session == null || session.status == SessionStatus.FINISHED) return log.w { "$uuid: missing or already finished" }
    val last = streams.findBySession(uuid).mapNotNull { measurements.lastTime(it.id) }.maxOrNull()
    sessions.finish(uuid, last ?: clock.now())
  }

  /** Logs what the sync did, however it ended, and reports what shouldn't have happened. */
  private suspend fun downloadAndReport(device: AirBeamDevice): SyncState.Ended {
    val report = SyncReport(estimate = if (device is AirBeamDevice.Mini.V2) estimate() else null)
    var ending = "Interrupted" // stays when the user leaves the wizard, or something throws
    val end = try {
      downloadAndImport(device, report).also {
        ending = when (it) {
          is SyncState.Done -> "${it.outcome}"
          is SyncState.Failed -> "Failed ${it.reason}"
        }
      }
    } finally {
      log.i { report.line(ending) }
    }
    reportFault(end, report)
    return end
  }

  /**
   * Errors for the endings we'd want to fix, so each reaches Sentry by itself. A constant text and a call
   * site each keeps them separate issues; the numbers are in the summary, logged just before. A lost link or
   * a failed upload is expected and stays a warning; a refused discard or clear is reported by the connection.
   */
  private fun reportFault(end: SyncState.Ended, report: SyncReport) {
    when (end) {
      is SyncState.Failed -> when ((end.reason as? SyncFailure.Download)?.reason) {
        DownloadFailure.Timeout -> log.e { "AirBeam stopped sending its storage" }
        DownloadFailure.Rejected -> log.e { "AirBeam refused to send its storage" }
        else -> Unit
      }
      is SyncState.Done -> when {
        end.outcome == SyncOutcome.KeptCorrupted -> log.e { "Too many corrupt lines; storage kept" }
        end.outcome == SyncOutcome.Cleared && report.mobile.skipped > 0 ->
          log.e { "Storage cleared with mobile readings that had nowhere to go" }
      }
    }
  }

  private suspend fun downloadAndImport(device: AirBeamDevice, report: SyncReport): SyncState.Ended {
    val gate = CorruptionGate()
    val mobile = MobileStorageImporter(sessions, streams, measurements, phoneLocation)
    val fixed = FixedStorageImporter(sessions, fixedQueue)
    // Mini V2 only. On this phone: sync() let nothing else through.
    val saved = link.deviceState as? DeviceReportedState.HasSavedSession
    val session = saved?.let { sessions.find(it.sessionUuid.toString()) }

    var progress = Progress(fileSizeBytes = saved?.fileSizeBytes ?: 0)
    var end: StorageEvent? = null
    fun showProgress() {
      _state.value = if (device is AirBeamDevice.Mini.V2) progress.v2(session) else progress.v1()
    }
    showProgress()

    activity.phase.value = SyncActivity.downloading()
    link.downloadStorage().collect { event ->
      gate.observe(event)
      report.observe(event)
      when (event) {
        is StorageEvent.StepStarted -> {
          activity.phase.value = SyncActivity.downloading(event.step)
          progress = progress.copy(step = event.step, lines = 0, reportedLines = event.reportedCount)
        }
        is StorageEvent.Record -> {
          if (event.step.isFixed) report.fixedQueued += fixed.import(event.record) else mobile.import(event.record)
          report.mobile = mobile.count
          progress = progress.copy(lines = progress.lines + 1)
        }
        is StorageEvent.Corrupt -> progress = progress.copy(lines = progress.lines + 1)
        is StorageEvent.SizeReported -> progress = progress.copy(fileSizeBytes = event.fileSizeBytes)
        is StorageEvent.Readings -> {
          importV2(session, event.readings, mobile, fixed, report)
          report.mobile = mobile.count
          progress = progress.copy(receivedBytes = progress.receivedBytes + V2SyncEstimate.chunkBytes(event.records))
        }
        StorageEvent.Finished, is StorageEvent.Failed -> end = event
      }
      showProgress()
    }

    val failed = end as? StorageEvent.Failed
    if (failed != null || end == null) {
      return SyncState.Failed(SyncFailure.Download(failed?.reason ?: DownloadFailure.LinkLost))
    }

    _state.value = SyncState.Uploading
    activity.phase.value = SyncActivity.Uploading
    val uploaded = uploadFixed(fixed.queued)
    report.fixedLeft = fixed.queued.sumOf { fixedQueue.count(it) }
    val outcome = when {
      gate.failedSteps.isNotEmpty() -> SyncOutcome.KeptCorrupted
      !uploaded -> SyncOutcome.UploadPending
      !clearStorage() -> SyncOutcome.NotCleared
      else -> SyncOutcome.Cleared
    }
    return SyncState.Done(outcome, unplug = device !is AirBeamDevice.Mini.V2)
  }

  private suspend fun clearStorage(): Boolean {
    activity.phase.value = SyncActivity.Clearing
    return link.clearStorage()
  }

  /** Mini V2 says mobile vs fixed only through the local session's type. */
  private suspend fun importV2(
    session: Session?,
    readings: List<SensorReading>,
    mobile: MobileStorageImporter,
    fixed: FixedStorageImporter,
    report: SyncReport,
  ) {
    when (session?.type) {
      SessionType.FIXED -> report.fixedQueued += fixed.import(session.uuid, readings)
      SessionType.MOBILE -> mobile.import(session.uuid, readings)
      null -> {
        // Once per sync: a line per chunk would push everything else out of a report.
        if (mobile.count.skipped == 0) log.w { "Mini V2 readings without a saved session; dropped" }
        mobile.skip(readings)
      }
    }
  }

  /**
   * Uploads the whole queue, but answers only for [fromThisSync]: a session stuck since an earlier sync
   * isn't in this storage. True when none of them is left queued; `NotOnServer` ones were dropped.
   */
  private suspend fun uploadFixed(fromThisSync: Set<String>): Boolean =
    fixedUploader.uploadAll().filterKeys { it in fromThisSync }.values
      .all { it == FixedUploadResult.Uploaded || it == FixedUploadResult.NotOnServer }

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
