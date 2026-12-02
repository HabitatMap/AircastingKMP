package pl.llp.aircasting.explore

import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.domain.DataSource
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** The Explore header's NOW value: the station re-fetched every minute while collected. */
class RefreshingStationDetailsTest {
  @Test
  fun emits_the_station_at_once_then_again_every_minute() = runTest {
    val repo = FakeStationDetailsRepository(Result.success(LEONIA))
    val seen = mutableListOf<StationDetails>()
    backgroundScope.launch { repo.refreshing("u1").collect { seen += it } }

    runCurrent()
    assertEquals(1, seen.size)

    advanceTimeBy(REFRESH); runCurrent()
    assertEquals(2, seen.size)
    assertEquals(listOf("u1", "u1"), repo.uuids)
  }

  @Test
  fun a_failed_refresh_is_skipped_and_the_next_one_still_runs() = runTest {
    val repo = FakeStationDetailsRepository(Result.success(LEONIA))
    val seen = mutableListOf<StationDetails>()
    backgroundScope.launch { repo.refreshing("u1").collect { seen += it } }
    runCurrent()

    repo.result = Result.failure(RuntimeException("offline"))
    advanceTimeBy(REFRESH); runCurrent()
    assertEquals(1, seen.size) // the shown station stays

    repo.result = Result.success(LEONIA.copy(title = "Leonia NJ"))
    advanceTimeBy(REFRESH); runCurrent()
    assertEquals("Leonia NJ", seen.last().title)
  }

  @Test
  fun a_failed_first_fetch_fails_the_flow_so_the_screen_shows_Retry() = runTest {
    val repo = FakeStationDetailsRepository(Result.failure(RuntimeException("offline")))
    var failure: Throwable? = null
    backgroundScope.launch { repo.refreshing("u1").catch { failure = it }.collect {} }

    runCurrent()

    assertEquals("offline", failure?.message)
  }
}

private val REFRESH = 60.seconds
private val LEONIA = StationDetails(
  uuid = "u1", type = SessionType.FIXED, source = DataSource.Government, title = "Leonia", provider = "EPA",
  deviceModel = null, timeZone = TimeZone.UTC, streams = emptyList(),
)
