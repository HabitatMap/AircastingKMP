package pl.llp.aircasting.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import pl.llp.aircasting.active.SessionDetailsRepository
import pl.llp.aircasting.data.network.MobileSessionsSync
import pl.llp.aircasting.domain.StationDetails

/**
 * Our own mobile session's details: the DB, plus, per subscription, its notes from the server and (once)
 * its readings when the session came from the list walk. Graph, map, stats and notes read the same DB
 * flows, so they fill in as the downloads land.
 */
class MobileSessionDetailsRepository(
  private val local: SessionDetailsRepository,
  private val sync: MobileSessionsSync,
) : SessionDetailsRepository by local {
  override fun observe(uuid: String): Flow<StationDetails?> =
    merge(
      local.observe(uuid),
      flow<Nothing> { sync.syncNotes(uuid) },
      flow<Nothing> { sync.syncMeasurements(uuid) },
    )
}
