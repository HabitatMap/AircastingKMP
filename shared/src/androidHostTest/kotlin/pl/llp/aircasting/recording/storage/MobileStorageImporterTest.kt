package pl.llp.aircasting.recording.storage

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.storage.StoredRecord
import pl.llp.aircasting.data.local.LocalMeasurementRepository
import pl.llp.aircasting.data.local.LocalMeasurementStreamRepository
import pl.llp.aircasting.data.local.LocalSessionRepository
import pl.llp.aircasting.data.local.LocalUploadOutbox
import pl.llp.aircasting.data.local.testDatabase
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.session.Measurement
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.recording.PhoneLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class MobileStorageImporterTest {
  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries)
  private val streams = LocalMeasurementStreamRepository(db.measurementStreamQueries)
  private val measurements = LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries)
  private val outbox = LocalUploadOutbox(db.pendingUploadQueries)

  private val uuid = "d90ce4d3-1111-2222-3333-444455556666"
  private val phone = GeoLocation(52.23, 21.01)
  private val line = GeoLocation(50.0582475, 19.9261414)
  /** 11:19:37 on the wall clock in Warsaw (UTC+1 in January). */
  private val wallClock = LocalDateTime(2023, 1, 6, 11, 19, 37)
  private val instant = Instant.parse("2023-01-06T10:19:37Z")

  private fun importer(phoneFix: GeoLocation? = phone) =
    MobileStorageImporter(sessions, streams, measurements, StillPhone(phoneFix))

  private suspend fun seedSession(status: SessionStatus = SessionStatus.DISCONNECTED): Long {
    sessions.insert(
      Session(
        uuid = uuid, type = SessionType.MOBILE, status = status, name = "Walk", tags = emptyList(),
        startTime = instant - 3600.seconds, timeZone = "Europe/Warsaw", measurementInterval = 1.seconds,
      )
    )
    return streams.findOrCreate(uuid, "AirBeam3-PM2.5", "µg/m³", sensorTypeId = 3)
  }

  private fun record(location: GeoLocation? = line, wallClock: LocalDateTime = this.wallClock) =
    StoredRecord(uuid, wallClock, location, listOf(SensorReading("AirBeam3-PM2.5", "µg/m³", 7.0, null)))

  private suspend fun stored(streamId: Long) = measurements.observeRecent(streamId, limit = 10).first()

  @Test
  fun an_airbeam3_record_lands_in_its_disconnected_session_at_the_session_zone_and_is_queued_for_upload() = runTest {
    val pm25 = seedSession()

    assertEquals(1, importer().import(record()))

    assertEquals(listOf(Measurement(pm25, instant, 7.0, line)), stored(pm25))
    assertEquals(stored(pm25), outbox.pending(uuid, limit = 10))
  }

  @Test
  fun only_readings_newer_than_what_the_session_held_are_imported() = runTest {
    val pm25 = seedSession()
    measurements.insertRecorded(listOf(Measurement(pm25, instant, 1.0, phone)))
    val importer = importer()

    assertEquals(0, importer.import(record()))
    assertEquals(0, importer.import(record(wallClock = LocalDateTime(2023, 1, 6, 11, 19, 36))))
    assertEquals(1, importer.import(record(wallClock = LocalDateTime(2023, 1, 6, 11, 19, 38))))
  }

  @Test
  fun a_session_that_is_recording_is_left_alone() = runTest {
    val pm25 = seedSession(SessionStatus.RECORDING)

    assertEquals(0, importer().import(record()))
    assertTrue(stored(pm25).isEmpty())
  }

  @Test
  fun a_session_not_on_this_phone_is_skipped_and_not_created() = runTest {
    assertEquals(0, importer().import(record()))
    assertEquals(null, sessions.find(uuid))
  }

  @Test
  fun what_became_of_each_reading_is_counted() = runTest {
    val pm25 = seedSession()
    measurements.insertRecorded(listOf(Measurement(pm25, instant, 1.0, phone)))
    val importer = importer()

    importer.import(record()) // held already
    importer.import(record(wallClock = LocalDateTime(2023, 1, 6, 11, 19, 38)))
    importer.import(record(wallClock = LocalDateTime(2023, 1, 6, 11, 19, 38))) // sent twice
    importer.import(record().copy(sessionUuid = "not-on-this-phone"))
    importer.import(uuid, listOf(SensorReading("Unknown-X", "?", 9.0, instant)))

    assertEquals(MobileImportCount(stored = 1, alreadyHere = 2, skipped = 2), importer.count)
  }

  @Test
  fun a_record_without_a_location_takes_the_sessions_last_known_location() = runTest {
    val pm25 = seedSession()
    val walked = GeoLocation(50.1, 19.9)
    measurements.insertRecorded(listOf(Measurement(pm25, instant - 60.seconds, 1.0, walked)))

    importer().import(record(location = null))

    assertEquals(walked, stored(pm25).first().location)
  }

  @Test
  fun without_any_session_location_the_phone_location_is_used() = runTest {
    val pm25 = seedSession()

    importer().import(record(location = null))

    assertEquals(phone, stored(pm25).single().location)
  }

  /** Its live and stored readings share the AirBeam's clock, and it replays the newest first. */
  @Test
  fun `a mini v2 reading older than the newest stored one is imported and a repeated one is not`() = runTest {
    val pm25 = seedSession()
    measurements.insertRecorded(listOf(Measurement(pm25, instant, 1.0, phone)))
    val importer = importer()
    fun at(time: Instant) = listOf(SensorReading("AirBeam3-PM2.5", "µg/m³", 9.0, time))

    assertEquals(1, importer.import(uuid, at(instant - 60.seconds)))
    assertEquals(0, importer.import(uuid, at(instant)))
  }

  @Test
  fun a_mini_v2_reading_keeps_its_own_time() = runTest {
    val pm25 = seedSession()
    val at = Instant.fromEpochSeconds(1_700_000_000)

    importer().import(uuid, listOf(SensorReading("AirBeam3-PM2.5", "µg/m³", 9.0, at)))

    assertEquals(at, stored(pm25).single().time)
  }
}

private class StillPhone(private val fix: GeoLocation?) : PhoneLocation {
  override fun latest() = fix
  override suspend fun track() = Unit
  override suspend fun awaitFix() = error("unused")
}