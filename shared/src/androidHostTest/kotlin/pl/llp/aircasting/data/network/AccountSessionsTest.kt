package pl.llp.aircasting.data.network

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AccountSessionsTest {
  private val asked = mutableListOf<String>()

  private fun accountSessions(signedIn: Boolean = true, mobile: HttpStatusCode, fixed: HttpStatusCode): AccountSessions {
    val client = createAircastingHttpClient(MockEngine { request ->
      asked += request.url.encodedPath
      val status = if ("mobile_sessions" in request.url.encodedPath) mobile else fixed
      if (status != HttpStatusCode.OK) respondError(status)
      else respond("""{"uuid":"u","title":"t","time_zone":"UTC","streams":{}}""", status, headersOf(HttpHeaders.ContentType, "application/json"))
    })
    val auth = StoredAuthSession(MapSettings()).apply { if (signedIn) start("tok", AccountProfile("u", "u@example.com")) }
    return AccountSessions(MobileSessionsApi(client), FixedSessionsApi(client), auth)
  }

  @Test
  fun a_fixed_session_is_found_after_mobile_answers_404() = runTest {
    assertEquals(true, accountSessions(mobile = HttpStatusCode.NotFound, fixed = HttpStatusCode.OK).has("u"))
  }

  @Test
  fun two_404s_mean_the_account_does_not_have_it() = runTest {
    assertEquals(false, accountSessions(mobile = HttpStatusCode.NotFound, fixed = HttpStatusCode.NotFound).has("u"))
  }

  @Test
  fun any_other_failure_is_unknown() = runTest {
    assertNull(accountSessions(mobile = HttpStatusCode.NotFound, fixed = HttpStatusCode.InternalServerError).has("u"))
  }

  @Test
  fun signed_out_is_unknown_and_asks_nothing() = runTest {
    assertNull(accountSessions(signedIn = false, mobile = HttpStatusCode.NotFound, fixed = HttpStatusCode.NotFound).has("u"))
    assertEquals(emptyList(), asked)
  }
}
