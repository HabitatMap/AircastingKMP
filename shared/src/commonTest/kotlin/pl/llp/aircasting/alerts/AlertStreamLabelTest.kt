package pl.llp.aircasting.alerts

import pl.llp.aircasting.i18n.EnStrings
import kotlin.test.Test
import kotlin.test.assertEquals

/** Figma 2218:2643 names each stream card: `PM 2.5`, `Ozone`, `Nitrogen Dioxide (NO₂)`, `Temperature`, `Humidity`. */
class AlertStreamLabelTest {

  @Test
  fun `particulate matter keeps the chip label`() {
    assertEquals("PM 2.5", alertStreamLabel("AirBeamMini-PM2.5", EnStrings))
    assertEquals("PM 1", alertStreamLabel("AirBeam3-PM1", EnStrings))
  }

  @Test
  fun `temperature and humidity get their full names`() {
    assertEquals("Temperature", alertStreamLabel("AirBeam3-F", EnStrings))
    assertEquals("Humidity", alertStreamLabel("AirBeam3-RH", EnStrings))
  }

  @Test
  fun `gases get their full names`() {
    assertEquals("Ozone", alertStreamLabel("Government-O3", EnStrings))
    assertEquals("Nitrogen Dioxide (NO₂)", alertStreamLabel("Government-NO2", EnStrings))
  }

  @Test
  fun `an unknown sensor falls back to the chip label`() {
    assertEquals("CO", alertStreamLabel("Government-CO", EnStrings))
  }
}
