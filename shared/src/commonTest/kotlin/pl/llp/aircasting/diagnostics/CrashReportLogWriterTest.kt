package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger
import co.touchlab.kermit.loggerConfigInit
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

class CrashReportLogWriterTest {
  private val reporter = FakeCrashReporter()
  private val log = Logger(loggerConfigInit(CrashReportLogWriter(reporter)), tag = "Upload")

  @Test
  fun `debug and verbose lines stay on the device`() {
    log.v { "raw frame" }
    log.d { "mtu" }

    assertEquals(emptyList(), reporter.breadcrumbs)
  }

  @Test
  fun `info and warn leave a breadcrumb but no report`() {
    log.i { "started" }
    log.w(IllegalStateException("offline")) { "will retry" }

    assertEquals(listOf("I/Upload: started", "W/Upload: will retry (IllegalStateException)"), reporter.breadcrumbs)
    assertEquals(emptyList(), reporter.recorded)
  }

  @Test
  fun `an error reports its own exception`() {
    val failure = IllegalStateException("boom")

    log.e(failure) { "configuration failed" }

    assertEquals(listOf("E/Upload: configuration failed (IllegalStateException)"), reporter.breadcrumbs)
    assertSame(failure, reporter.recorded.single())
  }

  @Test
  fun `an error without an exception is still reported`() {
    log.e { "rows unsendable" }

    assertEquals("Upload: rows unsendable", assertIs<LoggedError>(reporter.recorded.single()).message)
  }

  @Test
  fun `an exception quoting a server payload is replaced by its type`() {
    val quoting = SerializationException("Unexpected token. JSON input: {session_token: secret}")

    log.e(IllegalStateException("wrapper", quoting)) { "create failed" }

    val reported = assertIs<LoggedError>(reporter.recorded.single())
    assertEquals("Upload: create failed (IllegalStateException)", reported.message)
    assertEquals(null, reported.cause)
  }

  @Test
  fun `a refused request reports its status but not the response body`() = runTest {
    val client = HttpClient(MockEngine { respondError(HttpStatusCode.UnprocessableEntity, "jane@example.com") }) {
      expectSuccess = true
    }
    val refused = assertFailsWith<ClientRequestException> { client.get("/sessions") }

    log.e(refused) { "create failed" }

    assertEquals("Upload: create failed (ClientRequestException 422)", reporter.recorded.single().message)
  }
}
