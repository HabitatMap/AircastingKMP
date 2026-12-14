package pl.llp.aircasting.alerts

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.network.ThresholdAlertsApi
import pl.llp.aircasting.data.network.createAircastingHttpClient
import pl.llp.aircasting.domain.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteThresholdAlertsTest {

  private val requests = mutableListOf<HttpRequestData>()
  private var fails = false

  private val auth = StoredAuthSession(MapSettings()).apply { start("tok", AccountProfile("me", "me@example.com")) }

  private val alerts = RemoteThresholdAlerts(
    ThresholdAlertsApi(
      createAircastingHttpClient(
        MockEngine { request ->
          requests += request
          if (fails) respond("", HttpStatusCode.InternalServerError)
          else respond(AlertList, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
      )
    ),
    auth,
  )

  @Test
  fun `forStation maps hours to frequencies`() = runTest {
    assertEquals(listOf(Pm25), alerts.forStation(UUID, DataSource.AirBeam))
  }

  @Test
  fun `forStation signed out is null and sends nothing`() = runTest {
    auth.end()

    assertNull(alerts.forStation(UUID, DataSource.AirBeam))
    assertTrue(requests.isEmpty())
  }

  @Test
  fun `forStation is null when the server fails`() = runTest {
    fails = true

    assertNull(alerts.forStation(UUID, DataSource.AirBeam))
  }

  @Test
  fun `replace returns the stored set`() = runTest {
    assertEquals(listOf(Pm25), alerts.replace(UUID, DataSource.AirBeam, listOf(Pm25)))
  }

  @Test
  fun `replace is null when the server fails`() = runTest {
    fails = true

    assertNull(alerts.replace(UUID, DataSource.AirBeam, listOf(Pm25)))
  }

  @Test
  fun `replace signed out is null and sends nothing`() = runTest {
    auth.end()

    assertNull(alerts.replace(UUID, DataSource.AirBeam, listOf(Pm25)))
    assertTrue(requests.isEmpty())
  }

  private companion object {
    const val UUID = "uuid-1"
    val Pm25 = StreamAlerts(
      "AirBeam3-PM2.5",
      above = AlertSetting(35.0, AlertFrequency.Daily),
      below = AlertSetting(5.0, AlertFrequency.Hourly),
    )
    val AlertList = """
      [{"sensor_name":"AirBeam3-PM2.5","above":{"threshold_value":35.0,"frequency":24},
        "below":{"threshold_value":5.0,"frequency":1}}]
    """.trimIndent()
  }
}
