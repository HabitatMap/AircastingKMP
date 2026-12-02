package pl.llp.aircasting.data.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import pl.llp.aircasting.export.ExportResult
import kotlin.test.Test
import kotlin.test.assertEquals

/** The server emails the CSV; the phone only asks and reads the status. */
class RemoteSessionExportTest {
  private val requests = mutableListOf<HttpRequestData>()

  @Test
  fun asks_the_server_to_email_the_session_to_the_address() = runTest {
    val result = export { respond("""{"success_message":"ok"}""", HttpStatusCode.OK, JSON) }
      .send(UUID, "me@example.com")

    assertEquals(ExportResult.Sent, result)
    val request = requests.single()
    assertEquals("/api/sessions/export_by_uuid.json", request.url.encodedPath)
    assertEquals(UUID, request.url.parameters["uuid"])
    assertEquals("me@example.com", request.url.parameters["email"])
  }

  /** The spec's 400 is an unknown uuid: a mobile session the upload loop hasn't created there yet. */
  @Test
  fun bad_request_means_the_session_is_not_on_the_server_yet() = runTest {
    val result = export { respondError(HttpStatusCode.BadRequest) }.send(UUID, "me@example.com")

    assertEquals(ExportResult.NotUploaded, result)
  }

  @Test
  fun a_server_error_fails() = runTest {
    val result = export { respondError(HttpStatusCode.InternalServerError) }.send(UUID, "me@example.com")

    assertEquals(ExportResult.Failed, result)
  }

  @Test
  fun no_connection_fails() = runTest {
    val result = export { throw IOException("offline") }.send(UUID, "me@example.com")

    assertEquals(ExportResult.Failed, result)
  }

  private fun export(answer: suspend MockRequestHandleScope.() -> HttpResponseData) =
    RemoteSessionExport(
      ExportApi(
        createAircastingHttpClient(
          MockEngine { request ->
            requests += request
            answer()
          },
        ),
      ),
    )

  private companion object {
    const val UUID = "8d7a3f2e-0000-4000-8000-000000000001"
    val JSON = headersOf(HttpHeaders.ContentType, "application/json")
  }
}
