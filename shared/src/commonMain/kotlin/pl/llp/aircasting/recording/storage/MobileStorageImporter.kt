package pl.llp.aircasting.recording.storage

import co.touchlab.kermit.Logger
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.storage.StoredRecord
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.session.Measurement
import pl.llp.aircasting.domain.session.MeasurementRepository
import pl.llp.aircasting.domain.session.MeasurementStreamRepository
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.recording.DEFAULT_LOCATION
import pl.llp.aircasting.recording.PhoneLocation
import kotlin.time.Instant

/**
 * Puts mobile measurements from an AirBeam's storage into their session on this phone, from where the
 * upload loop sends them. Legacy `SDCardMobileSessionsProcessor`, `V2MobileMeasurementsInserter`.
 * One instance per sync: it remembers what each session held when the sync first reached it.
 */
class MobileStorageImporter(
  private val sessions: SessionRepository,
  private val streams: MeasurementStreamRepository,
  private val measurements: MeasurementRepository,
  private val phoneLocation: PhoneLocation,
) {
  private val log = Logger.withTag("StorageImport")
  private val targets = mutableMapOf<String, Target?>()

  /** AirBeam3 and Mini V1: the device's wall clock, read in the session's zone (decision 2). */
  suspend fun import(record: StoredRecord): Int {
    val target = targetFor(record.sessionUuid) ?: return 0
    val time = record.wallClock.toInstant(target.zone)
    return insert(target, record.readings.map { it to time }, record.location)
  }

  /** Mini V2: each reading carries its own time. */
  suspend fun import(sessionUuid: String, readings: List<SensorReading>): Int {
    val target = targetFor(sessionUuid) ?: return 0
    return insert(target, readings.mapNotNull { reading -> reading.measuredAt?.let { reading to it } }, location = null)
  }

  private suspend fun insert(target: Target, readings: List<Pair<SensorReading, Instant>>, location: GeoLocation?): Int {
    val rows = readings.mapNotNull { (reading, time) ->
      val stream = target.streams[reading.sensorName] ?: return@mapNotNull null
      if (stream.newestAtStart != null && time <= stream.newestAtStart) return@mapNotNull null
      Measurement(stream.id, time, reading.value, location ?: target.location)
    }
    return measurements.insertRecorded(rows)
  }

  /** Null: the session's data is not imported. Looked up once per sync, skips included. */
  private suspend fun targetFor(uuid: String): Target? {
    if (uuid in targets) return targets[uuid]
    val session = sessions.find(uuid)
    val target = when {
      session == null -> null.also { log.w { "$uuid: not on this phone; skipped" } }
      session.type != SessionType.MOBILE || session.status != SessionStatus.DISCONNECTED ->
        null.also { log.i { "$uuid: ${session.type} ${session.status}; skipped" } }
      else -> Target(
        zone = TimeZone.of(session.timeZone),
        streams = streams.findBySession(uuid).associate { it.sensorName to StreamAtStart(it.id, measurements.lastTime(it.id)) },
        location = measurements.lastLocation(uuid) ?: phoneLocation.latest() ?: DEFAULT_LOCATION,
      )
    }
    targets[uuid] = target
    return target
  }

  private class Target(val zone: TimeZone, val streams: Map<String, StreamAtStart>, val location: GeoLocation)
  private class StreamAtStart(val id: Long, val newestAtStart: Instant?)
}