package pl.llp.aircasting.explore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.ui.chart.ChartPoint
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

sealed interface StationGraphState {
  data object Loading : StationGraphState
  /** Sorted by x, 24 h ending at the newest point. */
  data class Ready(val points: List<ChartPoint>) : StationGraphState
  data object Error : StationGraphState
}

/**
 * One stream's graph. One instance per stream (keyed by stream id at the call site), so switching
 * chips back and forth doesn't refetch, and a failed graph never takes the header down with it.
 *
 * Once loaded, it adds the newer readings every [pollEvery], but only while the screen collects
 * [state]: an off-screen graph (another screen on top, app in the background) stops polling 5 s later,
 * and catches up at once when visible again.
 */
class StationGraphViewModel(
  private val uuid: String,
  private val stream: StationStream,
  private val timeZone: TimeZone,
  private val repository: StationMeasurementsRepository,
  // Sorting and shifting a day of readings stays off the main thread.
  private val compute: CoroutineDispatcher = Dispatchers.Default,
  private val pollEvery: Duration = 60.seconds,
  private val now: () -> Instant = { Clock.System.now() },
) : ViewModel() {
  private val loaded = MutableStateFlow<StationGraphState>(StationGraphState.Loading)

  /** Where the next poll starts: the newest reading once loaded, then each poll's end. Null until loaded. */
  private val fetchedUntil = MutableStateFlow<Instant?>(null)

  // WhileSubscribed(5 s): a rotation re-subscribes within it, so it doesn't restart the polling.
  val state: StateFlow<StationGraphState> = merge(loaded, polling())
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StationGraphState.Loading)

  // Last: the flows above must exist before load() runs. The first load runs even unwatched: the
  // screen subscribes as it creates this ViewModel anyway.
  init { load() }

  fun load() {
    // Never reported: nothing to anchor the 24 h on, so nothing to fetch.
    val newest = stream.measuredAt ?: run { loaded.value = StationGraphState.Ready(emptyList()); return }
    loaded.value = StationGraphState.Loading
    viewModelScope.launch {
      loaded.value = try {
        StationGraphState.Ready(
          withContext(compute) { last24h(repository.measurements(uuid, stream.sensorName, newest, timeZone)) },
        ).also { fetchedUntil.value = newest }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        log.w(e) { "Station $uuid ${stream.sensorName} graph load failed" }
        StationGraphState.Error // no polling: fetchedUntil stays null until Retry loads
      }
    }
  }

  /**
   * Emits nothing; runs only while [state] is collected. Waits for the load, then polls whenever the
   * last fetch is [pollEvery] old, so a re-subscription after a while off-screen polls at once.
   */
  private fun polling() = flow<Nothing> {
    while (true) {
      val until = fetchedUntil.filterNotNull().first()
      val wait = until + pollEvery - now()
      if (wait.isPositive()) delay(wait)
      if (!poll(until)) delay(pollEvery) // failed: fetchedUntil unchanged, so don't retry at once
    }
  }

  /** Appends what came after [after] up to now. A failure keeps the graph and returns false. */
  private suspend fun poll(after: Instant): Boolean {
    val end = now()
    return try {
      val fresh = repository.since(uuid, stream.sensorName, after, end, timeZone)
      val current = (loaded.value as? StationGraphState.Ready)?.points.orEmpty()
      if (fresh.isNotEmpty()) loaded.value = StationGraphState.Ready(withContext(compute) { last24h(current + fresh) })
      fetchedUntil.value = end
      true
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      log.w(e) { "Station $uuid ${stream.sensorName} graph poll failed" }
      false
    }
  }

  private companion object {
    val log = Logger.withTag("StationGraph")
  }
}
