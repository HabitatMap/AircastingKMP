package pl.llp.aircasting.domain.session

import kotlin.time.Instant

data class FixedReading(val sessionUuid: String, val sensorName: String, val time: Instant, val value: Double)

/**
 * Fixed readings from AirBeam storage, kept until `POST /fixed_sessions/{uuid}/measurements` took
 * them. Durable, so nothing depends on the upload working before the AirBeam's storage is wiped.
 */
interface FixedUploadQueue {
  /** Duplicates of a queued (session, sensor, time) are ignored. */
  suspend fun enqueue(readings: List<FixedReading>)

  suspend fun sessions(): List<String>

  /** Oldest first, for one session and only the named streams. */
  suspend fun pending(sessionUuid: String, sensorNames: Collection<String>, limit: Int): List<FixedReading>

  suspend fun acknowledge(readings: List<FixedReading>)

  suspend fun count(sessionUuid: String): Long

  suspend fun countAll(): Long

  /** Forget everything queued for [sessionUuid]. */
  suspend fun drop(sessionUuid: String)
}
