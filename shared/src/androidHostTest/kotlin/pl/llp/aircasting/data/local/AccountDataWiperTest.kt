package pl.llp.aircasting.data.local

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class AccountDataWiperTest {
  private val db = testDatabase()
  private val auth = StoredAuthSession(MapSettings())

  @Test
  fun signing_out_deletes_every_session_with_its_streams_and_the_threshold_overrides() = runTest {
    auth.start("user-token", AccountProfile("adam", "adam@mail.com"))
    insertSession("recording", SessionType.MOBILE, SessionStatus.RECORDING)
    insertSession("not-uploaded", SessionType.MOBILE, SessionStatus.FINISHED)
    insertSession("fixed", SessionType.FIXED, SessionStatus.RECORDING)
    db.measurementStreamQueries.insertStreamIfAbsent("not-uploaded", "AirBeam-PM2.5", "µg/m³", null)
    db.sensorThresholdQueries.upsertOverride("AirBeam-PM2.5", 0, 5, 10, 20, 50)
    val wiper = AccountDataWiper(auth, db, UnconfinedTestDispatcher(testScheduler))
    backgroundScope.launch { wiper.wipeWhenSignedOut() } // never returns; cancelled with the test
    runCurrent()
    assertEquals(3, db.sessionQueries.selectAllSessions().executeAsList().size) // signed in: kept

    auth.end()
    runCurrent()

    assertEquals(emptyList(), db.sessionQueries.selectAllSessions().executeAsList())
    assertEquals(emptyList(), db.measurementStreamQueries.selectStreamsBySession("not-uploaded").executeAsList())
    assertEquals(emptyList(), db.sensorThresholdQueries.selectOverrides().executeAsList())
  }

  @Test
  fun the_server_threshold_defaults_survive_sign_out() = runTest {
    val defaultsBefore = db.sensorThresholdQueries.selectDefaults().executeAsList()
    val wiper = AccountDataWiper(auth, db, UnconfinedTestDispatcher(testScheduler))
    backgroundScope.launch { wiper.wipeWhenSignedOut() }
    runCurrent() // signed out from the start: the launch-time wipe runs

    assertEquals(defaultsBefore, db.sensorThresholdQueries.selectDefaults().executeAsList())
  }

  private fun insertSession(uuid: String, type: SessionType, status: SessionStatus) =
    db.sessionQueries.insertSession(
      uuid = uuid, type = type, status = status, name = uuid, tags = emptyList(), device_id = null,
      device_model = null, start_time = Instant.fromEpochMilliseconds(0), end_time = null, latitude = null,
      longitude = null, is_indoor = false, is_contributing_to_crowd_map = true, time_zone = "UTC",
      measurement_interval_millis = 1_000, session_token = null,
    )
}
