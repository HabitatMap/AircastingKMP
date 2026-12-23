package pl.llp.aircasting.recording.storage

import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.bluetooth.FakeAirBeamLink
import pl.llp.aircasting.bluetooth.v2_firmware_specific.DeviceReportedState
import pl.llp.aircasting.data.local.LocalSessionRepository
import pl.llp.aircasting.data.local.testDatabase
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

class SavedSessionCheckTest {
  private val link = FakeAirBeamLink()
  private val sessions = LocalSessionRepository(testDatabase().sessionQueries)
  private val uuid = Uuid.random()
  private var onAccount: Boolean? = false
  private val check = SavedSessionCheck(link, sessions) { onAccount }

  @Test
  fun nothing_saved_leaves_the_device_alone() = runTest {
    link.deviceState = DeviceReportedState.Idle

    assertNull(check())
    assertEquals(0, link.discards)
  }

  /** The phone's own copy settles it, also offline or before the session was uploaded. */
  @Test
  fun a_session_on_this_phone_is_kept_without_asking_the_server() = runTest {
    link.deviceState = DeviceReportedState.HasSavedSession(uuid, 100)
    sessions.insert(session(SessionType.MOBILE, SessionStatus.DISCONNECTED))

    assertEquals(SavedSession.OnPhone, check())
    assertEquals(0, link.discards)
  }

  /** A finished session takes no more readings, so a sync could only drop them. */
  @Test
  fun a_finished_mobile_session_is_discarded_without_asking_the_server() = runTest {
    link.deviceState = DeviceReportedState.HasSavedSession(uuid, 100)
    sessions.insert(session(SessionType.MOBILE, SessionStatus.FINISHED))
    onAccount = true

    assertEquals(SavedSession.Discarded, check())
    assertEquals(1, link.discards)
  }

  /** Fixed readings go to the server, which takes the ones from before the finish. */
  @Test
  fun a_finished_fixed_session_can_still_be_synced() = runTest {
    link.deviceState = DeviceReportedState.HasSavedSession(uuid, 100)
    sessions.insert(session(SessionType.FIXED, SessionStatus.FINISHED))

    assertEquals(SavedSession.OnPhone, check())
    assertEquals(0, link.discards)
  }

  @Test
  fun a_session_the_account_does_not_have_is_discarded() = runTest {
    link.deviceState = DeviceReportedState.HasSavedSession(uuid, 100)

    assertEquals(SavedSession.Discarded, check())
    assertEquals(1, link.discards)
  }

  @Test
  fun a_session_only_the_server_has_is_kept() = runTest {
    link.deviceState = DeviceReportedState.HasSavedSession(uuid, 100)
    onAccount = true

    assertEquals(SavedSession.NotOnPhone, check())
    assertEquals(0, link.discards)
  }

  /** Offline or signed out: a delete can't be undone, so never on a guess. */
  @Test
  fun a_session_the_server_could_not_be_asked_about_is_kept() = runTest {
    link.deviceState = DeviceReportedState.HasSavedSession(uuid, 100)
    onAccount = null

    assertEquals(SavedSession.NotOnPhone, check())
    assertEquals(0, link.discards)
  }

  @Test
  fun a_refused_discard_is_reported() = runTest {
    link.deviceState = DeviceReportedState.HasSavedSession(uuid, 100)
    link.discardResult = false

    assertEquals(SavedSession.DiscardFailed, check())
  }

  private fun session(type: SessionType, status: SessionStatus) = Session(
    uuid = uuid.toString(), type = type, status = status, name = "s", tags = emptyList(),
    startTime = Instant.parse("2023-01-01T00:00:00Z"), timeZone = "UTC", measurementInterval = 1.seconds,
  )
}
