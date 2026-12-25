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

/** What became of the mobile readings of one sync. [skipped]: they had no session or stream here to go into. */
data class MobileImportCount(val stored: Int = 0, val alreadyHere: Int = 0, val skipped: Int = 0)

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

  var count = MobileImportCount()
    private set

  /** AirBeam3 and Mini V1: the device's wall clock, read in the session's zone (decision 2). */
  suspend fun import(record: StoredRecord): Int {
    val target = targetFor(record.sessionUuid) ?: return skip(record.readings)
    val time = record.wallClock.toInstant(target.zone)
    // Its live readings were stamped by the phone's clock, so the same moment can sit a second or two away
    // from the stored one: only what is newer is surely not here yet.
    val newer = record.readings.filter { reading ->
      target.streams[reading.sensorName]?.newestAtStart?.let { time > it } ?: true
    }
    count = count.copy(alreadyHere = count.alreadyHere + record.readings.size - newer.size)
    return insert(target, newer.map { it to time }, record.location)
  }

  /**
   * Mini V2: each reading carries the AirBeam's own time, live ones too, so a repeated one has the same
   * `(stream, time)` and the insert ignores it. No newer-than filter: it replays the newest first.
   */
  suspend fun import(sessionUuid: String, readings: List<SensorReading>): Int {
    val target = targetFor(sessionUuid) ?: return skip(readings)
    return insert(target, readings.mapNotNull { reading -> reading.measuredAt?.let { reading to it } }, location = null)
  }

  /** Counts readings that have no session here to go into. */
  fun skip(readings: List<SensorReading>): Int {
    count = count.copy(skipped = count.skipped + readings.size)
    return 0
  }

  private suspend fun insert(target: Target, readings: List<Pair<SensorReading, Instant>>, location: GeoLocation?): Int {
    val (known, unknown) = readings.partition { (reading, _) -> reading.sensorName in target.streams }
    val rows = known.map { (reading, time) ->
      val stream = target.streams.getValue(reading.sensorName)
      Measurement(stream.id, time, reading.value, location ?: target.location)
    }
    val stored = measurements.insertRecorded(rows)
    count = MobileImportCount(
      stored = count.stored + stored,
      alreadyHere = count.alreadyHere + known.size - stored,
      skipped = count.skipped + unknown.size,
    )
    return stored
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