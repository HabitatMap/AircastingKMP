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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pl.llp.aircasting.domain.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * `/api/v3/fixed_sessions/{uuid}/threshold_alerts`: bearer auth, one entry per stream with an `above` and a
 * `below` (null = none), and PUT replaces the caller's whole set on the session. Government stations have
 * the same API under `/api/v3/stations/{uuid}`.
 */
class ThresholdAlertsApiTest {

  private val requests = mutableListOf<HttpRequestData>()

  private fun api(body: String = AlertList) = ThresholdAlertsApi(
    createAircastingHttpClient(
      MockEngine { request ->
        requests += request
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
      }
    )
  )

  @Test
  fun `alerts gets the session's alerts with bearer auth`() = runTest {
    api().alerts("tok-123", "uuid-1", DataSource.AirBeam)

    val request = requests.single()
    assertEquals(HttpMethod.Get, request.method)
    assertEquals("/api/v3/fixed_sessions/uuid-1/threshold_alerts", request.url.encodedPath)
    assertEquals("Bearer tok-123", request.headers[HttpHeaders.Authorization])
  }

  @Test
  fun `alerts parses both directions and a missing one as null`() = runTest {
    assertEquals(Parsed, api().alerts("tok-123", "uuid-1", DataSource.AirBeam))
  }

  @Test
  fun `replace puts the whole set and returns what the server stored`() = runTest {
    val stored = api().replace("tok-123", "uuid-1", DataSource.AirBeam, Parsed)

    val request = requests.single()
    assertEquals(HttpMethod.Put, request.method)
    assertEquals("/api/v3/fixed_sessions/uuid-1/threshold_alerts", request.url.encodedPath)
    assertEquals("Bearer tok-123", request.headers[HttpHeaders.Authorization])
    val alerts = Json.parseToJsonElement((request.body as TextContent).text).jsonObject.getValue("alerts").jsonArray
    val pm25 = alerts[0].jsonObject
    assertEquals("AirBeam3-PM2.5", pm25.getValue("sensor_name").jsonPrimitive.content)
    val above = pm25.getValue("above").jsonObject
    assertEquals(35.5, above.getValue("threshold_value").jsonPrimitive.content.toDouble())
    assertEquals(1, above.getValue("frequency").jsonPrimitive.content.toInt())
    assertEquals(5.0, pm25.getValue("below").jsonObject.getValue("threshold_value").jsonPrimitive.content.toDouble())
    // No alert that way: the key is left out, which the server reads the same as null.
    assertFalse("below" in (alerts[1] as JsonObject))
    assertEquals(Parsed, stored)
  }

  @Test
  fun `a government station reads and saves under stations`() = runTest {
    val api = api()
    api.alerts("tok-123", "gov-1", DataSource.Government)
    api.replace("tok-123", "gov-1", DataSource.Government, emptyList())

    assertEquals(
      listOf("/api/v3/stations/gov-1/threshold_alerts", "/api/v3/stations/gov-1/threshold_alerts"),
      requests.map { it.url.encodedPath },
    )
  }

  private companion object {
    val AlertList = """
      [{"sensor_name":"AirBeam3-PM2.5","above":{"threshold_value":35.5,"frequency":1},
        "below":{"threshold_value":5.0,"frequency":24}},
       {"sensor_name":"AirBeam3-RH","above":{"threshold_value":80.0,"frequency":24},"below":null}]
    """.trimIndent()

    val Parsed = listOf(
      StreamAlertsDto("AirBeam3-PM2.5", above = AlertSettingDto(35.5, 1), below = AlertSettingDto(5.0, 24)),
      StreamAlertsDto("AirBeam3-RH", above = AlertSettingDto(80.0, 24), below = null),
    )
  }
}
