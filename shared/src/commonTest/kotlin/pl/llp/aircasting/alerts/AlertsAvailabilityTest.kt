package pl.llp.aircasting.alerts

import kotlinx.datetime.TimeZone
import pl.llp.aircasting.domain.DataSource
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class AlertsAvailabilityTest {

  private val airBeam = StationDetails(
    uuid = "uuid-1",
    type = SessionType.FIXED,
    source = DataSource.AirBeam,
    title = "Backyard",
    provider = "me",
    deviceModel = "AirBeamMini",
    timeZone = TimeZone.UTC,
    streams = listOf(StationStream(1, "AirBeamMini-PM2.5", "µg/m³", value = 12, min = null, max = null, measuredAt = null)),
  )

  @Test
  fun `a live AirBeam fixed station takes alerts`() {
    assertTrue(airBeam.acceptsAlerts)
  }

  @Test
  fun `a government station does not because the server has no stream for it`() {
    assertFalse(airBeam.copy(source = DataSource.Government).acceptsAlerts)
  }

  @Test
  fun `a finished session does not since nothing new will arrive`() {
    assertFalse(airBeam.copy(endTime = Instant.fromEpochSeconds(0)).acceptsAlerts)
  }

  @Test
  fun `a mobile session does not like legacy`() {
    assertFalse(airBeam.copy(type = SessionType.MOBILE).acceptsAlerts)
  }

  @Test
  fun `alert streams carry the raw sensor name and unit`() {
    assertEquals(listOf(AlertStream("AirBeamMini-PM2.5", "µg/m³")), airBeam.alertStreams)
  }
}
