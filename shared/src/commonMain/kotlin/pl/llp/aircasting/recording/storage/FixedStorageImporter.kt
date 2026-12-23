package pl.llp.aircasting.recording.storage

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.storage.StoredRecord
import pl.llp.aircasting.domain.session.FixedReading
import pl.llp.aircasting.domain.session.FixedUploadQueue
import pl.llp.aircasting.domain.session.SessionRepository
import kotlin.time.Instant

/**
 * Queues fixed measurements from an AirBeam's storage for `FixedStorageUploader`. Every session
 * is queued, known on this phone or not: the server decides. One instance per sync.
 */
class FixedStorageImporter(
  private val sessions: SessionRepository,
  private val queue: FixedUploadQueue,
  private val phoneZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) {
  private val zones = mutableMapOf<String, TimeZone>()

  private val _queued = mutableSetOf<String>()
  /** The sessions this sync queued readings for. */
  val queued: Set<String> get() = _queued

  /** AirBeam3 and Mini V1: the wall clock in the session's zone, else the phone's (decision 2). */
  suspend fun import(record: StoredRecord): Int {
    val zone = zones.getOrPut(record.sessionUuid) {
      sessions.find(record.sessionUuid)?.let { TimeZone.of(it.timeZone) } ?: phoneZone()
    }
    val time = record.wallClock.toInstant(zone)
    return enqueue(record.sessionUuid, record.readings.map { it to time })
  }

  /** Mini V2: each reading carries its own time. */
  suspend fun import(sessionUuid: String, readings: List<SensorReading>): Int =
    enqueue(sessionUuid, readings.mapNotNull { reading -> reading.measuredAt?.let { reading to it } })

  private suspend fun enqueue(sessionUuid: String, readings: List<Pair<SensorReading, Instant>>): Int {
    _queued += sessionUuid
    queue.enqueue(readings.map { (reading, time) -> FixedReading(sessionUuid, reading.sensorName, time, reading.value) })
    return readings.size
  }
}
