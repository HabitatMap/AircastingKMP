package pl.llp.aircasting.settings.account

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.AuthState
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.local.testDatabase
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Instant

class UploadingSignOutTest {
  private val db = testDatabase()
  private val auth = StoredAuthSession(MapSettings()).apply { start("user-token", AccountProfile("adam", "adam@mail.com")) }
  private var uploads = 0
  private var uploadSucceeds = true
  private var tokenDuringUpload: String? = null

  @Test
  fun pending_work_is_uploaded_with_the_token_before_the_session_ends() = runTest {
    assertEquals(SignOutResult.Done, signOut()(discardUnsent = false))

    assertEquals(1, uploads)
    assertEquals("user-token", tokenDuringUpload)
    assertEquals(AuthState.SignedOut, auth.state.value)
  }

  @Test
  fun a_failed_upload_keeps_the_user_signed_in() = runTest {
    uploadSucceeds = false

    assertEquals(SignOutResult.NotUploaded, signOut()(discardUnsent = false))
    assertIs<AuthState.SignedIn>(auth.state.value)
  }

  @Test
  fun discarding_unsent_work_signs_out_without_trying_again() = runTest {
    uploadSucceeds = false

    assertEquals(SignOutResult.Done, signOut()(discardUnsent = true))
    assertEquals(0, uploads)
    assertEquals(AuthState.SignedOut, auth.state.value)
  }

  @Test
  fun a_recording_mobile_session_blocks_sign_out_before_anything_is_uploaded() = runTest {
    insertSession(SessionType.MOBILE, SessionStatus.RECORDING)

    assertEquals(SignOutResult.Recording, signOut()(discardUnsent = true))
    assertEquals(0, uploads)
    assertIs<AuthState.SignedIn>(auth.state.value)
  }

  @Test
  fun a_disconnected_mobile_session_blocks_sign_out_too() = runTest {
    insertSession(SessionType.MOBILE, SessionStatus.DISCONNECTED)

    assertEquals(SignOutResult.Recording, signOut()(discardUnsent = false))
  }

  @Test
  fun an_active_fixed_session_does_not_block_because_the_server_owns_it() = runTest {
    insertSession(SessionType.FIXED, SessionStatus.RECORDING)

    assertEquals(SignOutResult.Done, signOut()(discardUnsent = false))
  }

  private fun TestScope.signOut() = UploadingSignOut(
    db = db,
    uploadAll = { uploads++; tokenDuringUpload = auth.state.value.tokenOrNull; uploadSucceeds },
    auth = auth,
    ioDispatcher = UnconfinedTestDispatcher(testScheduler),
  )

  private fun insertSession(type: SessionType, status: SessionStatus) = db.sessionQueries.insertSession(
    uuid = "s1", type = type, status = status, name = "s1", tags = emptyList(), device_id = null,
    device_model = null, start_time = Instant.fromEpochMilliseconds(0), end_time = null, latitude = null,
    longitude = null, is_indoor = false, is_contributing_to_crowd_map = true, time_zone = "UTC",
    measurement_interval_millis = 1_000, session_token = null,
  )
}
