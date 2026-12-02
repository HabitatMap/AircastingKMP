package pl.llp.aircasting.explore

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import pl.llp.aircasting.data.network.ExploreMapApi
import pl.llp.aircasting.data.network.toStationDetails
import pl.llp.aircasting.domain.StationDetails
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

interface StationDetailsRepository {
  suspend fun station(uuid: String): StationDetails
}

class NetworkStationDetailsRepository(private val api: ExploreMapApi) : StationDetailsRepository {
  override suspend fun station(uuid: String): StationDetails = api.station(uuid).toStationDetails()
}

fun StationDetailsRepository.observe(uuid: String): Flow<StationDetails> = flow { emit(station(uuid)) }
/**
 * The Explore header, live: the station at once, then again every [every] while collected (the
 * screen's NOW value; an AirBeam reports about once a minute). A failed first fetch fails the flow, so
 * the screen shows Retry; a failed refresh is logged and skipped, keeping the shown station.
 */
fun StationDetailsRepository.refreshing(uuid: String, every: Duration = 60.seconds): Flow<StationDetails> = flow {
  emit(station(uuid))
  while (true) {
    delay(every)
    // Only the fetch is guarded: an exception from downstream (the collector) must not be swallowed.
    val fresh = try {
      station(uuid)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      log.w(e) { "Station $uuid refresh failed" }
      null
    }
    fresh?.let { emit(it) }
  }
}

private val log = Logger.withTag("StationDetails")
