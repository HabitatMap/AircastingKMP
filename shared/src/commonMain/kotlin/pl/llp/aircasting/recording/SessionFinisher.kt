package pl.llp.aircasting.recording

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.bluetooth.storage.DownloadFailure
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.recording.storage.SyncFailure
import pl.llp.aircasting.recording.storage.SyncOutcome
import pl.llp.aircasting.recording.storage.SyncState
import kotlin.time.Duration.Companion.seconds

/**
 * [uuid]: the session being finished, or the last one that was. [sync]: what its dialog shows; null while
 * there is nothing to show.
 */
data class FinishingSession(val uuid: String? = null, val sync: SyncState? = null)

/**
 * "Finish recording". Finishing has a Mini V2 wipe its storage (0x11), so while it still replays what it
 * stored out of reach ([ActiveSync]) this waits for the rest first. Not a storage sync (0x16), as legacy
 * `SyncAndFinishV2SessionDialog` does: sent to a running Mini V2, that can leave it recording nothing until
 * it is switched off and on (hardware, 2026-12-24).
 */
class SessionFinisher(
  private val engine: RecordingEngine,
  private val link: AirBeamLink,
  private val sessions: SessionRepository,
  /** Process-lifetime: leaving the screen must not leave the session open. */
  private val scope: CoroutineScope,
) {
  private val log = Logger.withTag("SessionFinisher")

  private val _state = MutableStateFlow(FinishingSession())
  val state: StateFlow<FinishingSession> = _state.asStateFlow()

  private var waiting: Job? = null

  suspend fun finish(uuid: String) {
    if (engine.activeSync.value?.uuid != uuid) return engine.finish(uuid)
    log.i { "$uuid: waiting for Active sync before finishing" }
    _state.value = FinishingSession(uuid)
    waiting = scope.launch { finishAfterSync(uuid) }
  }

  private suspend fun finishAfterSync(uuid: String) = coroutineScope {
    val dialog = launch {
      delay(DialogAfter)
      // Nearly done: a dialog would only flash.
      engine.activeSync.filterNotNull().dropWhile { it.remaining < 1.seconds }
        .collect { _state.value = FinishingSession(uuid, SyncState.DownloadingV2(it.percent, it.remaining)) }
    }
    engine.activeSync.first { it == null }
    dialog.cancelAndJoin()

    if (link.state.value is LinkState.Connected) {
      withContext(NonCancellable) { engine.finish(uuid) }
      val done = SyncState.Done(SyncOutcome.Cleared, unplug = false).takeIf { _state.value.sync != null }
      _state.value = FinishingSession(uuid, done)
    } else {
      // The AirBeam still holds the rest: the session stays open and the link goes on reconnecting.
      log.w { "$uuid: not finished, the AirBeam dropped during Active sync" }
      _state.value = FinishingSession(uuid, SyncState.Failed(SyncFailure.Download(DownloadFailure.LinkLost)))
    }
  }

  /** "Discard & finish": what arrived so far stays, the AirBeam wipes the rest. */
  suspend fun discard() {
    val uuid = _state.value.uuid ?: return
    val running = waiting?.takeIf { it.isActive } ?: return
    log.i { "$uuid: user discards the rest of Active sync" }
    running.cancelAndJoin()
    if (sessions.find(uuid)?.status != SessionStatus.FINISHED) engine.finish(uuid)
    _state.value = FinishingSession(uuid)
  }

  /** Closes the dialog. A session left open is back to normal, for a retry. */
  fun close() {
    _state.value = FinishingSession()
  }
}

private val DialogAfter = 1.seconds
