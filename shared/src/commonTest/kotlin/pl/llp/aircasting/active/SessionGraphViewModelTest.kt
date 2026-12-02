package pl.llp.aircasting.active

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.explore.StationGraphState
import pl.llp.aircasting.ui.chart.ChartPoint
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SessionGraphViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val warsaw = TimeZone.of("Europe/Warsaw")

  private fun viewModel(repo: FakeSessionDetailsRepository) =
    SessionGraphViewModel("s1", "AirBeamMini-PM2.5", warsaw, repo)

  /** The screen collecting the state, as collectAsStateWithLifecycle does while it is visible. */
  private fun TestScope.watch(vm: SessionGraphViewModel) = backgroundScope.launch { vm.state.collect {} }

  @Test
  fun shows_the_streams_points_from_the_whole_session() = runTest {
    val repo = FakeSessionDetailsRepository(points = MutableStateFlow(listOf(FIRST, TWO_DAYS_LATER)))
    val vm = viewModel(repo).also { watch(it) }
    assertEquals(StationGraphState.Loading, vm.state.value)

    advanceUntilIdle()

    // Unlike an Explore station, nothing is cut to the last 24 h.
    assertEquals(StationGraphState.Ready(listOf(FIRST, TWO_DAYS_LATER)), vm.state.value)
    assertEquals(listOf(PointsRequest("s1", "AirBeamMini-PM2.5", warsaw)), repo.pointRequests)
  }

  @Test
  fun no_readings_yet_is_an_empty_graph() = runTest {
    val vm = viewModel(FakeSessionDetailsRepository()).also { watch(it) }

    advanceUntilIdle()

    assertEquals(StationGraphState.Ready(emptyList()), vm.state.value)
  }

  @Test
  fun a_new_reading_extends_the_graph_through_the_same_subscription() = runTest {
    val repo = FakeSessionDetailsRepository(points = MutableStateFlow(listOf(FIRST)))
    val vm = viewModel(repo).also { watch(it) }
    advanceUntilIdle()

    repo.points.value = listOf(FIRST, TWO_DAYS_LATER); advanceUntilIdle()

    assertEquals(StationGraphState.Ready(listOf(FIRST, TWO_DAYS_LATER)), vm.state.value)
    assertEquals(1, repo.pointRequests.size)
  }

  @Test
  fun a_failed_read_is_Error_and_retry_recovers() = runTest {
    val repo = FakeSessionDetailsRepository(points = MutableStateFlow(listOf(FIRST)), failPoints = RuntimeException("disk"))
    val vm = viewModel(repo).also { watch(it) }
    advanceUntilIdle()
    assertEquals(StationGraphState.Error, vm.state.value)

    repo.failPoints = null
    vm.load(); advanceUntilIdle()

    assertEquals(StationGraphState.Ready(listOf(FIRST)), vm.state.value)
  }

  @Test
  fun a_graph_nobody_watches_stops_reading_the_repository() = runTest {
    val repo = FakeSessionDetailsRepository(points = MutableStateFlow(listOf(FIRST)))
    val screen = watch(viewModel(repo))
    advanceUntilIdle()
    assertEquals(1, repo.points.subscriptionCount.value)

    screen.cancel() // the screen went off-screen
    advanceTimeBy(4.seconds); runCurrent()
    assertEquals(1, repo.points.subscriptionCount.value) // a rotation re-subscribes within the 5 s grace

    advanceTimeBy(2.seconds); runCurrent()
    // The repository's flow is what polls the backend: no subscription, no polling.
    assertEquals(0, repo.points.subscriptionCount.value)
  }

  @Test
  fun a_graph_watched_again_reads_the_repository_again() = runTest {
    val repo = FakeSessionDetailsRepository(points = MutableStateFlow(listOf(FIRST)))
    val vm = viewModel(repo)
    val screen = watch(vm)
    advanceUntilIdle()
    screen.cancel()
    advanceTimeBy(1.minutes); runCurrent()
    assertEquals(0, repo.points.subscriptionCount.value)

    watch(vm); runCurrent()

    assertEquals(1, repo.points.subscriptionCount.value)
    assertEquals(StationGraphState.Ready(listOf(FIRST)), vm.state.value)
  }
}

private val FIRST = ChartPoint(x = 0.0, y = 5.0)
private val TWO_DAYS_LATER = ChartPoint(x = 2 * 86_400.0, y = 7.0)
