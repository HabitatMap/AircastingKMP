package pl.llp.aircasting.recording.storage

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.storage.StoredRecord
import pl.llp.aircasting.data.local.LocalFixedUploadQueue
import pl.llp.aircasting.data.local.LocalSessionRepository
import pl.llp.aircasting.data.local.testDatabase
import pl.llp.aircasting.domain.session.FixedReading
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class FixedStorageImporterTest {
  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries)
  private val queue = LocalFixedUploadQueue(db.fixedUploadQueueQueries)

  private val uuid = "f1ed0000-1111-2222-3333-444455556666"
  private val pm25 = "AirBeam3-PM2.5"
  /** 11:19:37 on the wall clock, in January. */
  private val wallClock = LocalDateTime(2023, 1, 6, 11, 19, 37)

  private val importer = FixedStorageImporter(sessions, queue, phoneZone = { TimeZone.of("America/New_York") })

  private fun record() = StoredRecord(uuid, wallClock, location = null, listOf(SensorReading(pm25, "µg/m³", 7.0, null)))

  private suspend fun queued() = queue.pending(uuid, listOf(pm25), limit = 10)

  @Test
  fun an_airbeam3_record_is_queued_at_the_sessions_zone() = runTest {
    sessions.insert(
      Session(
        uuid = uuid, type = SessionType.FIXED, status = SessionStatus.RECORDING, name = "Balcony", tags = emptyList(),
        startTime = Instant.parse("2023-01-01T00:00:00Z"), timeZone = "Europe/Warsaw", measurementInterval = 1.minutes,
      )
    )

    assertEquals(1, importer.import(record()))

    assertEquals(listOf(FixedReading(uuid, pm25, Instant.parse("2023-01-06T10:19:37Z"), 7.0)), queued())
  }

  @Test
  fun a_session_not_on_this_phone_is_queued_at_the_phones_zone() = runTest {
    importer.import(record())

    assertEquals(Instant.parse("2023-01-06T16:19:37Z"), queued().single().time)
  }

  @Test
  fun a_mini_v2_reading_keeps_its_own_time() = runTest {
    val at = Instant.fromEpochSeconds(1_700_000_000)

    importer.import(uuid, listOf(SensorReading(pm25, "µg/m³", 9.0, at)))

    assertEquals(listOf(FixedReading(uuid, pm25, at, 9.0)), queued())
  }

  @Test
  fun a_reading_downloaded_twice_is_queued_once() = runTest {
    importer.import(record())
    importer.import(record())

    assertEquals(1, queued().size)
  }
}