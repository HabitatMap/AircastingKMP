package pl.llp.aircasting.mydata

import kotlinx.coroutines.flow.Flow
import pl.llp.aircasting.domain.session.Session

/** One stream's whole-session aggregates; all null when the stream never got a reading. */
data class StreamSummary(
  val sensorName: String,
  val unitSymbol: String,
  val avg: Double? = null,
  val min: Double? = null,
  val max: Double? = null,
)

data class PastSession(val session: Session, val streams: List<StreamSummary>)

interface PastSessionsRepository {
  /**
   * Finished sessions, mobile (AirBeam and phone mic) and fixed, newest first, each with its streams'
   * aggregates (always null for fixed ones until the server sends them).
   */
  fun observe(): Flow<List<PastSession>>

  /**
   * Hides the session at once and leaves the server's DELETE to the upload loop, so it works offline
   * (legacy `markForRemoval` + sync). The row is purged once the server has deleted it.
   */
  suspend fun delete(uuid: String)
}
