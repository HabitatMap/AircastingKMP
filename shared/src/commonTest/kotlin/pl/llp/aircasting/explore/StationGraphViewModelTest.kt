package pl.llp.aircasting.explore

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.ui.chart.ChartPoint
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class StationGraphViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  // The sort runs off the main thread; in tests it shares the test scheduler so runCurrent covers it.
  // The clock follows virtual time, so delay() and now() agree.
  // runCurrent, not advanceUntilIdle: a watched graph polls forever, so the scheduler is never idle.
  private fun TestScope.viewModel(repo: FakeStationMeasurementsRepository, stream: StationStream = STREAM) =
    StationGraphViewModel(
      "0b7e3f5a", stream, TimeZone.UTC, repo, compute = StandardTestDispatcher(testScheduler),
      now = { OPENED_AT + testScheduler.currentTime.milliseconds },
    ).also { created += it }

  /** The screen collecting the state, as collectAsStateWithLifecycle does while it is visible. */
  private fun TestScope.watch(vm: StationGraphViewModel) = backgroundScope.launch { vm.state.collect {} }

  private val created = mutableListOf<StationGraphViewModel>()

  /** runTest that stops the graphs' polling at the end: a loop left running keeps runTest from finishing. */
  private fun graphTest(body: suspend TestScope.() -> Unit) = runTest {
    try { body() } finally { created.forEach { it.viewModelScope.cancel() } }
  }

  @Test
  fun loads_the_streams_points_sorted_and_cut_to_24_h() = graphTest {
    val repo = FakeStationMeasurementsRepository(Result.success(listOf(NEWEST, TOO_OLD, OLDEST_KEPT)))
    val vm = viewModel(repo).also { watch(it) }
    assertEquals(StationGraphState.Loading, vm.state.value)

    runCurrent()

    assertEquals(StationGraphState.Ready(listOf(OLDEST_KEPT, NEWEST)), vm.state.value)
    assertEquals(listOf(MeasurementsRequest("0b7e3f5a", "AirBeam-PM2.5", MEASURED_AT, TimeZone.UTC)), repo.requests)
  }

  @Test
  fun a_stream_that_never_reported_is_an_empty_graph_without_a_request() = graphTest {
    val repo = FakeStationMeasurementsRepository(Result.success(listOf(NEWEST)))
    val vm = viewModel(repo, STREAM.copy(value = null, measuredAt = null)).also { watch(it) }

    runCurrent()
    advanceTimeBy(POLL * 3); runCurrent()

    assertEquals(StationGraphState.Ready(emptyList()), vm.state.value)
    assertTrue(repo.requests.isEmpty())
    assertTrue(repo.sinceRequests.isEmpty())
  }

  @Test
  fun a_failed_load_is_Error() = graphTest {
    val vm = viewModel(FakeStationMeasurementsRepository(Result.failure(RuntimeException("offline")))).also { watch(it) }

    runCurrent()

    assertEquals(StationGraphState.Error, vm.state.value)
  }

  @Test
  fun retrying_after_an_error_shows_the_graph() = graphTest {
    val repo = FakeStationMeasurementsRepository(Result.failure(RuntimeException("offline")))
    val vm = viewModel(repo).also { watch(it) }
    runCurrent()

    repo.result = Result.success(listOf(NEWEST))
    vm.load(); runCurrent()

    assertEquals(StationGraphState.Ready(listOf(NEWEST)), vm.state.value)
  }

  @Test
  fun a_watched_graph_catches_up_at_once_then_adds_the_new_readings_every_minute() = graphTest {
    val repo = FakeStationMeasurementsRepository(Result.success(listOf(OLDEST_KEPT, NEWEST)))
    val vm = viewModel(repo).also { watch(it) }
    runCurrent()
    // The 24 h ended at the newest reading, minutes ago: the gap up to now is fetched right away.
    assertEquals(listOf(SinceRequest(MEASURED_AT, OPENED_AT)), repo.sinceRequests)
    repo.sinceResult = Result.success(listOf(NEXT))

    advanceTimeBy(POLL); runCurrent()

    // NEXT moves the 24 h window on: OLDEST_KEPT falls out.
    assertEquals(StationGraphState.Ready(listOf(NEWEST, NEXT)), vm.state.value)
    assertEquals(SinceRequest(OPENED_AT, OPENED_AT + POLL), repo.sinceRequests.last())
  }

  @Test
  fun a_failed_poll_keeps_the_graph_and_retries_the_same_range_a_minute_later() = graphTest {
    val repo = FakeStationMeasurementsRepository(Result.success(listOf(NEWEST)))
    val vm = viewModel(repo).also { watch(it) }
    runCurrent()
    repo.sinceResult = Result.failure(RuntimeException("offline"))
    advanceTimeBy(POLL); runCurrent()

    assertEquals(StationGraphState.Ready(listOf(NEWEST)), vm.state.value)

    advanceTimeBy(POLL); runCurrent()
    assertEquals(3, repo.sinceRequests.size) // catch-up, failed, retry: no tight loop after a failure
    assertEquals(OPENED_AT, repo.sinceRequests.last().after)
  }

  @Test
  fun a_graph_nobody_watches_does_not_poll() = graphTest {
    val repo = FakeStationMeasurementsRepository(Result.success(listOf(NEWEST)))
    val screen = watch(viewModel(repo))
    runCurrent()

    screen.cancel() // the screen went off-screen
    advanceTimeBy(10.minutes); runCurrent()

    assertEquals(1, repo.sinceRequests.size) // only the catch-up while it was visible
  }

  @Test
  fun a_graph_watched_again_catches_up_at_once() = graphTest {
    val repo = FakeStationMeasurementsRepository(Result.success(listOf(NEWEST)))
    val vm = viewModel(repo)
    val screen = watch(vm)
    runCurrent()
    screen.cancel()
    advanceTimeBy(10.minutes); runCurrent()

    watch(vm); runCurrent()

    assertEquals(SinceRequest(OPENED_AT, OPENED_AT + 10.minutes), repo.sinceRequests.last())
  }
}

private val MEASURED_AT = Instant.fromEpochMilliseconds(1793282400000)
/** When the graph opens (virtual time 0): a few minutes after the station's newest reading. */
private val OPENED_AT = MEASURED_AT + 5.minutes
private val STREAM = StationStream(7, "AirBeam-PM2.5", "µg/m³", value = 12, min = 5, max = 20, measuredAt = MEASURED_AT)
private val NEWEST = ChartPoint(200_000.0, 12.0)
private val OLDEST_KEPT = ChartPoint(200_000.0 - 86_400, 8.0)
private val NEXT = ChartPoint(200_060.0, 14.0)
private val POLL = 60.seconds
private val TOO_OLD = ChartPoint(200_000.0 - 86_401, 99.0)
