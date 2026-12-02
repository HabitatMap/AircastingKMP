package pl.llp.aircasting.data.local

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.active.SessionDetailsRepository
import pl.llp.aircasting.data.network.FixedSessionsSync
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.ui.chart.ChartPoint
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Our own fixed session's details: the DB, like a mobile session's, plus syncs from the backend while
 * subscribed (header: the session, once; graph: that stream's last 24 h, then every [pollEvery] while
 * the session is live). The stored values show at once; the synced ones arrive through the same DB flow.
 */
class FixedSessionDetailsRepository(
  private val local: SessionDetailsRepository,
  private val sync: FixedSessionsSync,
  private val pollEvery: Duration = 60.seconds,
) : SessionDetailsRepository by local {
  override fun observe(uuid: String): Flow<StationDetails?> =
    merge(local.observe(uuid), flow<Nothing> { sync.syncSession(uuid) })

  override fun observePoints(uuid: String, sensorName: String, timeZone: TimeZone): Flow<List<ChartPoint>> =
    merge(local.observePoints(uuid, sensorName, timeZone), syncingPoints(uuid, sensorName))

  /**
   * Emits nothing: keeps the stream's readings fresh while the graph is open. The AirBeam uploads about
   * once a minute. Each round refreshes the session first: its newest reading is what [FixedSessionsSync.syncMeasurements]
   * fetches up to, and a finish on the server ends the loop. Finished sessions get no new readings.
   */
  private fun syncingPoints(uuid: String, sensorName: String) = flow<Nothing> {
    sync.syncMeasurements(uuid, sensorName)
    while (isLive(uuid)) {
      delay(pollEvery)
      sync.syncSession(uuid)
      sync.syncMeasurements(uuid, sensorName)
    }
  }

  /** Stored and not finished. A deleted session isn't live either. */
  private suspend fun isLive(uuid: String) = local.observe(uuid).first()?.let { it.endTime == null } == true
}
