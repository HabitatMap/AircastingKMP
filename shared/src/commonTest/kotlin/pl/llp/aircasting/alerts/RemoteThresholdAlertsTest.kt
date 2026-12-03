package pl.llp.aircasting.alerts

import com.russhwolf.settings.MapSettings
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
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.network.ThresholdAlertsApi
import pl.llp.aircasting.data.network.createAircastingHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteThresholdAlertsTest {

  private val requests = mutableListOf<HttpRequestData>()

  /** Answers [failing] requests (method + path) with a 500, the rest as the server would. */
  private val failing = mutableSetOf<Pair<HttpMethod, String>>()

  private val auth = StoredAuthSession(MapSettings()).apply { start("tok", AccountProfile("me", "me@example.com")) }

  private val alerts = RemoteThresholdAlerts(
    ThresholdAlertsApi(
      createAircastingHttpClient(
        MockEngine { request ->
          requests += request
          val json = headersOf(HttpHeaders.ContentType, "application/json")
          when {
            request.method to request.url.encodedPath in failing -> respond("", HttpStatusCode.InternalServerError)
            request.method == HttpMethod.Get -> respond(AlertList, HttpStatusCode.OK, json)
            request.method == HttpMethod.Post -> respond("""{"id":99}""", HttpStatusCode.Created, json)
            else -> respond("", HttpStatusCode.NoContent)
          }
        }
      )
    ),
    auth,
    timezoneOffsetSeconds = { 3600 },
  )

  @Test
  fun `forSession keeps only that session's alerts`() = runTest {
    assertEquals(
      listOf(ThresholdAlert(7, "AirBeam3-PM2.5", 35.0, AlertFrequency.Daily)),
      alerts.forSession(UUID),
    )
  }

  @Test
  fun `forSession signed out is null and sends nothing`() = runTest {
    auth.end()

    assertNull(alerts.forSession(UUID))
    assertTrue(requests.isEmpty())
  }

  @Test
  fun `forSession is null when the server fails`() = runTest {
    failing += HttpMethod.Get to "/api/fixed/threshold_alerts"

    assertNull(alerts.forSession(UUID))
  }

  @Test
  fun `apply sends the changes in order with the device offset and hours`() = runTest {
    val ok = alerts.apply(
      UUID,
      listOf(AlertChange.Delete(7), AlertChange.Create("AirBeam3-PM2.5", AlertSetting(50.0, AlertFrequency.Daily))),
    )

    assertTrue(ok)
    assertEquals(listOf(HttpMethod.Delete, HttpMethod.Post), requests.map { it.method })
    assertEquals("/api/fixed/threshold_alerts/7", requests[0].url.encodedPath)
    val data = Json.parseToJsonElement((requests[1].body as TextContent).text).jsonObject.getValue("data").jsonObject
    assertEquals(UUID, data.getValue("session_uuid").jsonPrimitive.content)
    assertEquals("AirBeam3-PM2.5", data.getValue("sensor_name").jsonPrimitive.content)
    assertEquals(50.0, data.getValue("threshold_value").jsonPrimitive.content.toDouble())
    assertEquals(24, data.getValue("frequency").jsonPrimitive.content.toInt())
    assertEquals(3600, data.getValue("timezone_offset").jsonPrimitive.content.toInt())
  }

  @Test
  fun `apply reports a failure but still sends the other changes`() = runTest {
    failing += HttpMethod.Delete to "/api/fixed/threshold_alerts/7"

    val ok = alerts.apply(
      UUID,
      listOf(AlertChange.Delete(7), AlertChange.Create("AirBeam3-PM1", AlertSetting(10.0, AlertFrequency.Hourly))),
    )

    assertFalse(ok)
    assertEquals(listOf(HttpMethod.Delete, HttpMethod.Post), requests.map { it.method })
  }

  @Test
  fun `apply signed out fails without sending`() = runTest {
    auth.end()

    assertFalse(alerts.apply(UUID, listOf(AlertChange.Delete(7))))
    assertTrue(requests.isEmpty())
  }

  private companion object {
    const val UUID = "uuid-1"
    val AlertList = """
      [{"id":7,"session_uuid":"uuid-1","sensor_name":"AirBeam3-PM2.5","threshold_value":35.0,"frequency":24,"timezone_offset":0},
       {"id":8,"session_uuid":"uuid-2","sensor_name":"AirBeam3-PM2.5","threshold_value":12.0,"frequency":1,"timezone_offset":0}]
    """.trimIndent()
  }
}
