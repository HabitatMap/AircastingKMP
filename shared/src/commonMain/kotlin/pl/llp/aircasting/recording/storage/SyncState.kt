package pl.llp.aircasting.recording.storage

import pl.llp.aircasting.bluetooth.storage.DownloadFailure
import pl.llp.aircasting.bluetooth.storage.StorageStep
import kotlin.time.Duration

sealed interface SyncState {
  data object Idle : SyncState

  /** AirBeam3 / Mini V1: [lines] of the [reportedLines] the firmware announced for [step]. */
  data class DownloadingV1(val step: StorageStep?, val lines: Int, val reportedLines: Int) : SyncState

  /** Mini V2: 0..99 while records stream; [remaining] is the estimate for what is left. */
  data class DownloadingV2(val percent: Int, val remaining: Duration) : SyncState

  data object Uploading : SyncState

  /** The sync is over. */
  sealed interface Ended : SyncState

  /** [unplug]: AirBeam3 and Mini V1 should be unplugged now (legacy's last wizard step). */
  data class Done(val outcome: SyncOutcome, val unplug: Boolean) : Ended

  data class Failed(val reason: SyncFailure) : Ended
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

  /** Mini V2 held a finished mobile session or one that isn't on the account: deleted, nothing downloaded. */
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
