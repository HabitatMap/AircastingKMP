package pl.llp.aircasting.active

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.explore.StationGraphState

/**
 * One stream's graph for our own session: the whole session, live. One instance per stream
 * (keyed by stream id at the call site), like StationGraphViewModel.
 *
 * The repository is read only while the screen collects [state]: for a fixed session that read is
 * what polls the backend, so an off-screen graph (another screen on top, app in the background)
 * stops polling 5 s later and resumes, with a catch-up sync, when it is visible again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionGraphViewModel(
  private val uuid: String,
  private val sensorName: String,
  private val timeZone: TimeZone,
  private val repository: SessionDetailsRepository,
) : ViewModel() {
  /** Bumped by a retry: flatMapLatest drops the failed read and starts a fresh one. */
  private val attempts = MutableStateFlow(0)

  // WhileSubscribed(5 s): a rotation re-subscribes within it, so it doesn't restart the read.
  val state: StateFlow<StationGraphState> = attempts
    .flatMapLatest { attempt ->
      repository.observePoints(uuid, sensorName, timeZone)
        .map<_, StationGraphState> { StationGraphState.Ready(it) }
        .onStart { if (attempt > 0) emit(StationGraphState.Loading) } // the first load starts as Loading anyway
        .catch { e ->
          log.w(e) { "Session $uuid $sensorName graph failed" }
          emit(StationGraphState.Error)
        }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StationGraphState.Loading)

  /** Retry after Error. */
  fun load() = attempts.update { it + 1 }

  private companion object {
    val log = Logger.withTag("SessionGraph")
  }
}
