package pl.llp.aircasting.bluetooth.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Where an AirBeam Mini reports its battery. Legacy: `SyncableAirBeamReader` (V1) and
 * `AirBeamMiniV2Configurator.parseStatus` (V2).
 */
class BatteryLevelParsingTest {

  @Test
  fun `mini v1 battery characteristic sends a percent string`() {
    assertEquals(85, AirBeamProtocol.Standard.parseBatteryLevel("85%"))
  }

  @Test
  fun `mini v1 battery text with voltage and load as legacy ios saw it`() {
    assertEquals(53, AirBeamProtocol.Standard.parseBatteryLevel("3.56V  53% Load"))
  }

  @Test
  fun `mini v1 text without a percent is no battery level`() {
    assertNull(AirBeamProtocol.Standard.parseBatteryLevel("hello"))
  }

  @Test
  fun `mini v2 status byte 1 is the battery level when discharging as a negative number`() {
    val idle = byteArrayOf(0x00, (-42).toByte())
    assertEquals(42, AirBeamProtocol.MiniV2.parseBatteryLevel(idle))
  }

  @Test
  fun `mini v2 status byte 1 is positive while charging`() {
    val running = byteArrayOf(0x02, 77) + ByteArray(16)
    assertEquals(77, AirBeamProtocol.MiniV2.parseBatteryLevel(running))
  }

  @Test
  fun `mini v2 ready to sync carries no battery byte`() {
    val readyToSync = byteArrayOf(0x03, 50) + ByteArray(7)
    assertNull(AirBeamProtocol.MiniV2.parseBatteryLevel(readyToSync))
  }

  @Test
  fun `mini v2 status too short for a battery byte is no battery level`() {
    assertNull(AirBeamProtocol.MiniV2.parseBatteryLevel(byteArrayOf(0x00)))
  }
}
