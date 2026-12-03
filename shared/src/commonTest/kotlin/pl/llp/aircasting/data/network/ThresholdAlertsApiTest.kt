package pl.llp.aircasting.data.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `/api/fixed/threshold_alerts` as the backend implements it (`Api::Fixed::ThresholdAlertsController`):
 * token as HTTP Basic, create body wrapped in `data`, `frequency` in hours.
 */
class ThresholdAlertsApiTest {

  private val requests = mutableListOf<HttpRequestData>()

  private fun api(body: String, status: HttpStatusCode = HttpStatusCode.OK) = ThresholdAlertsApi(
    createAircastingHttpClient(
      MockEngine { request ->
        requests += request
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
      }
    )
  )

  @Test
  fun `alerts sends the token as basic auth with X as the password`() = runTest {
    api("[]").alerts("tok-123")

    // base64("tok-123:X"): the alerts controller only reads Basic, unlike the v3 endpoints.
    assertEquals("Basic dG9rLTEyMzpY", requests.single().headers[HttpHeaders.Authorization])
  }

  @Test
  fun `alerts parses the server list`() = runTest {
    val alerts = api(AlertList).alerts("tok-123")

    assertEquals(
      listOf(ThresholdAlertDto(7, "uuid-1", "AirBeam3-PM2.5", 35.5, frequency = 24, timezoneOffset = -18000)),
      alerts,
    )
    assertEquals("/api/fixed/threshold_alerts", requests.single().url.encodedPath)
  }

  @Test
  fun `createAlert posts the alert wrapped in data and returns its id`() = runTest {
    val id = api("""{"id":42}""", HttpStatusCode.Created)
      .createAlert("tok-123", NewThresholdAlertDto("uuid-1", "AirBeam3-PM2.5", 35.5, frequency = 1, timezoneOffset = 3600))

    val request = requests.single()
    assertEquals(HttpMethod.Post, request.method)
    assertEquals("Basic dG9rLTEyMzpY", request.headers[HttpHeaders.Authorization])
    val data = Json.parseToJsonElement((request.body as TextContent).text).jsonObject.getValue("data").jsonObject
    assertEquals("uuid-1", data.getValue("session_uuid").jsonPrimitive.content)
    assertEquals("AirBeam3-PM2.5", data.getValue("sensor_name").jsonPrimitive.content)
    assertEquals(35.5, data.getValue("threshold_value").jsonPrimitive.content.toDouble())
    assertEquals(1, data.getValue("frequency").jsonPrimitive.content.toInt())
    assertEquals(3600, data.getValue("timezone_offset").jsonPrimitive.content.toInt())
    assertEquals(42L, id)
  }

  @Test
  fun `deleteAlert deletes by id`() = runTest {
    api("", HttpStatusCode.NoContent).deleteAlert("tok-123", 7)

    val request = requests.single()
    assertEquals(HttpMethod.Delete, request.method)
    assertEquals("/api/fixed/threshold_alerts/7", request.url.encodedPath)
    assertEquals("Basic dG9rLTEyMzpY", request.headers[HttpHeaders.Authorization])
  }

  private companion object {
    val AlertList = """
      [{"id":7,"session_uuid":"uuid-1","sensor_name":"AirBeam3-PM2.5","threshold_value":35.5,
        "frequency":24,"timezone_offset":-18000}]
    """.trimIndent()
  }
}
