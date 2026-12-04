package pl.llp.aircasting.alerts

import kotlin.test.Test
import kotlin.test.assertEquals

class AlertChangesTest {

  private val pm25 = ThresholdAlert(id = 7, sensorName = PM25, threshold = 35.0, frequency = AlertFrequency.Hourly)

  @Test
  fun `turning an alert on creates it`() {
    val changes = alertChanges(current = emptyList(), wanted = mapOf(PM25 to AlertSetting(35.0, AlertFrequency.Hourly)))

    assertEquals(listOf(AlertChange.Create(PM25, AlertSetting(35.0, AlertFrequency.Hourly))), changes)
  }

  @Test
  fun `turning an alert off deletes it`() {
    val changes = alertChanges(current = listOf(pm25), wanted = mapOf(PM25 to null))

    assertEquals(listOf(AlertChange.Delete(7)), changes)
  }

  @Test
  fun `an unchanged alert sends nothing`() {
    val changes = alertChanges(current = listOf(pm25), wanted = mapOf(PM25 to AlertSetting(35.0, AlertFrequency.Hourly)))

    assertEquals(emptyList(), changes)
  }

  @Test
  fun `an edited alert is deleted then created again`() {
    val changes = alertChanges(current = listOf(pm25), wanted = mapOf(PM25 to AlertSetting(50.0, AlertFrequency.Daily)))

    assertEquals(
      listOf(AlertChange.Delete(7), AlertChange.Create(PM25, AlertSetting(50.0, AlertFrequency.Daily))),
      changes,
    )
  }

  @Test
  fun `all deletes go before any create`() {
    val pm1 = ThresholdAlert(id = 8, sensorName = PM1, threshold = 10.0, frequency = AlertFrequency.Hourly)

    val changes = alertChanges(
      current = listOf(pm1, pm25),
      wanted = mapOf(PM1 to AlertSetting(12.0, AlertFrequency.Hourly), PM25 to null),
    )

    assertEquals(
      listOf(AlertChange.Delete(8), AlertChange.Delete(7), AlertChange.Create(PM1, AlertSetting(12.0, AlertFrequency.Hourly))),
      changes,
    )
  }

  @Test
  fun `a sensor missing from wanted keeps its alert`() {
    val changes = alertChanges(current = listOf(pm25), wanted = emptyMap())

    assertEquals(emptyList(), changes)
  }

  @Test
  fun `frequency maps to the server hours and back`() {
    assertEquals(1, AlertFrequency.Hourly.hours)
    assertEquals(24, AlertFrequency.Daily.hours)
    assertEquals(AlertFrequency.Hourly, AlertFrequency.fromHours(1))
    assertEquals(AlertFrequency.Daily, AlertFrequency.fromHours(24))
  }

  @Test
  fun `an unknown frequency from the server reads as daily like legacy`() {
    assertEquals(AlertFrequency.Daily, AlertFrequency.fromHours(6))
  }

  private companion object {
    const val PM25 = "AirBeam3-PM2.5"
    const val PM1 = "AirBeam3-PM1"
  }
}
