package pl.llp.aircasting.diagnostics

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.AuthState
import pl.llp.aircasting.settings.app.AppPreferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReportedAccountTest {
  private val ada = AuthState.SignedIn("tok", AccountProfile("ada", "ada@example.com", id = 42))

  private suspend fun reported(auth: AuthState, server: String? = null) =
    reportedAccount(flowOf(auth), flowOf(AppPreferences(dataServerUrl = server))).first()

  @Test
  fun `the signed in account is reported on the default server`() = runTest {
    assertEquals(42L, reported(ada))
  }

  @Test
  fun `no account is reported when signed out`() = runTest {
    assertNull(reported(AuthState.SignedOut))
  }

  @Test
  fun `no account is reported on a custom server`() = runTest {
    assertNull(reported(ada, server = "https://air.example.org"))
  }
}
