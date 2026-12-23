package pl.llp.aircasting.data.local

import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.session.Measurement
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.recording.PhoneMicDeviceId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class InterruptedSessionsTest {
  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries)
  private val streams = LocalMeasurementStreamRepository(db.measurementStreamQueries)
  private val measurements = LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries)
  private val interrupted = InterruptedSessions(db)
  private val start = Instant.parse("2023-01-01T10:00:00Z")

  /** DISCONNECTED is the only status a storage sync imports into. */
  @Test
  fun an_airbeam_session_left_recording_becomes_disconnected() = runTest {
    insert("airbeam", deviceId = "24587CACA6B4")

    interrupted.recover()

    assertEquals(SessionStatus.DISCONNECTED, sessions.find("airbeam")!!.status)
    assertNull(sessions.find("airbeam")!!.endTime)
  }

  /** The microphone stopped with the app: nothing more can come. */
  @Test
  fun a_microphone_session_left_recording_finishes_at_its_last_reading() = runTest {
    insert("mic", deviceId = PhoneMicDeviceId)
    val stream = streams.findOrCreate("mic", "Phone Microphone", "dB")
    measurements.insertRecorded(
      listOf(1.minutes, 5.minutes).map { Measurement(stream, start + it, 40.0, GeoLocation(50.0, 19.9)) }
    )

    interrupted.recover()

    assertEquals(SessionStatus.FINISHED, sessions.find("mic")!!.status)
    assertEquals(start + 5.minutes, sessions.find("mic")!!.endTime)
  }

  @Test
  fun a_microphone_session_without_readings_finishes_at_its_start() = runTest {
    insert("mic", deviceId = PhoneMicDeviceId)

    interrupted.recover()

    assertEquals(start, sessions.find("mic")!!.endTime)
  }

  /** A fixed session records on its own, with or without the app. */
  @Test
  fun fixed_and_finished_sessions_are_left_alone() = runTest {
    insert("fixed", deviceId = "24587CACA6B4", type = SessionType.FIXED)
    insert("finished", deviceId = "24587CACA6B4", status = SessionStatus.FINISHED)

    interrupted.recover()

    assertEquals(SessionStatus.RECORDING, sessions.find("fixed")!!.status)
    assertEquals(SessionStatus.FINISHED, sessions.find("finished")!!.status)
  }

  private suspend fun insert(
    uuid: String,
    deviceId: String,
    type: SessionType = SessionType.MOBILE,
    status: SessionStatus = SessionStatus.RECORDING,
  ) = sessions.insert(
    Session(
      uuid = uuid, type = type, status = status, name = "s", tags = emptyList(), startTime = start,
      timeZone = "UTC", measurementInterval = 1.seconds, deviceId = deviceId,
    )
  )
}
