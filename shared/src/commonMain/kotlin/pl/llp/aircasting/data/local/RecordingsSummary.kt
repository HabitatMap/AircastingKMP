package pl.llp.aircasting.data.local

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import pl.llp.aircasting.data.local.db.AppDatabase
import pl.llp.aircasting.data.local.db.Measurement_streams
import pl.llp.aircasting.data.local.db.Sessions
import kotlin.time.Duration.Companion.milliseconds

/**
 * What the phone holds of the newest sessions, as text for a problem report: is data missing, and if so,
 * was it never received (a gap) or not uploaded yet. No names, tags, locations or values.
 */
class RecordingsSummary(
  private val db: AppDatabase,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  suspend fun text(): String = withContext(ioDispatcher) {
    val recordings = db.sessionQueries.selectNewest(limit = 5).executeAsList()
      .joinToString("\n") { describe(it) }
      .ifEmpty { "no sessions on this phone" }
    listOfNotNull(recordings, fixedQueue()).joinToString("\n\n")
  }

  /** Listed apart: a session in the queue may not be on this phone. Null when nothing waits. */
  private fun fixedQueue(): String? = db.fixedUploadQueueQueries.summary().executeAsList()
    .takeIf { it.isNotEmpty() }
    ?.joinToString("\n", prefix = "fixed readings from AirBeam storage, not uploaded:\n") {
      "  ${it.session_uuid}: ${it.readings} readings, ${it.oldest} to ${it.newest}"
    }

  private fun describe(session: Sessions): String {
    val pending = db.pendingUploadQueries.countPendingBySession(session.uuid).executeAsOne()
    val header = listOf(
      "${session.uuid}: ${session.type} ${session.status}, ${session.device_model}, " +
        "every ${session.measurement_interval_millis.milliseconds}",
      "  ${session.start_time} to ${session.end_time ?: "now"}, " +
        "finished on the server: ${session.is_finished_on_server}, not uploaded: $pending",
    )
    val streams = db.measurementStreamQueries.selectStreamsBySession(session.uuid).executeAsList()
    return (header + streams.map { "  ${it.sensor_name}: ${readings(it)}" }).joinToString("\n")
  }

  // The gap is worked out here: SQLite's LAG needs 3.25, and Android 9 ships 3.22.
  private fun readings(stream: Measurement_streams): String {
    val times = db.measurementQueries.selectTimesByStream(stream.id).executeAsList()
    if (times.isEmpty()) return "no readings"
    val range = "${times.size} readings, ${times.first()} to ${times.last()}"
    val (from, to) = times.zipWithNext().maxByOrNull { (a, b) -> b - a } ?: return range
    return "$range, longest gap ${to - from} from $from"
  }
}
