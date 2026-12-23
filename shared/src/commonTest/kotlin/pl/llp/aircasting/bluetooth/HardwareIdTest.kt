package pl.llp.aircasting.bluetooth

import kotlin.test.Test
import kotlin.test.assertEquals

class HardwareIdTest {

  @Test
  fun `Mini V1 and Mini V2 1-0-1 names are kept as they are`() {
    assertEquals("AirBeamMini:24587caca6b4", normalizeAirBeamName("AirBeamMini:24587caca6b4"))
    assertEquals("AirBeamMini:24587CACA6B4", normalizeAirBeamName("AirBeamMini:24587CACA6B4"))
  }

  /** 1.0.0 advertises the BLE address, which is the base address the other versions use plus 2. */
  @Test
  fun `Mini V2 1-0-0 name loses its colons and goes back to the base address`() {
    assertEquals("AirBeamMini:24587CACA6B4", normalizeAirBeamName("AirBeamMini:24:58:7C:AC:A6:B6"))
  }

  @Test
  fun `subtracting borrows across bytes and keeps leading zeros`() {
    assertEquals("AirBeamMini:00587CACA5FF", normalizeAirBeamName("AirBeamMini:00:58:7C:AC:A6:01"))
  }

  @Test
  fun `a name that is not a colon separated Mini address is left alone`() {
    assertEquals("AirBeamMini:not:hex", normalizeAirBeamName("AirBeamMini:not:hex"))
    assertEquals("AirBeam3:24:58:7C:AC:A6:B6", normalizeAirBeamName("AirBeam3:24:58:7C:AC:A6:B6"))
  }

  @Test
  fun `one Mini has the same hardware id on every firmware and platform`() {
    val android = mini(id = "24:58:7C:AC:A6:B6", name = "AirBeamMini:24:58:7C:AC:A6:B6")
    val ios = mini(id = "EF79B2C6-5E08-9FB0-C1E8-31E00BBB4942", name = "AirBeamMini:24587CACA6B4")

    assertEquals("24587CACA6B4", android.hardwareId)
    assertEquals("24587CACA6B4", ios.hardwareId)
  }

  @Test
  fun `a name without an id falls back to the Bluetooth id`() {
    assertEquals("ble-id", mini(id = "ble-id", name = "AirBeamMini").hardwareId)
  }

  private fun mini(id: String, name: String) = DiscoveredAirBeam(DeviceId(id), name, AirBeamDevice.Mini.V2)
}
