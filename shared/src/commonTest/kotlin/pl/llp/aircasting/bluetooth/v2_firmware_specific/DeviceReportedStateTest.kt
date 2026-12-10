package pl.llp.aircasting.bluetooth.v2_firmware_specific

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

import pl.llp.aircasting.bluetooth.protocol.AirBeamProtocol
import kotlin.uuid.Uuid

class DeviceReportedStateTest {
  private val savedUuid = Uuid.parse("d90ce4d3-1111-2222-3333-444455556666")
  /** The firmware's own uuid byte order, as the 0x13 config writes it. */
  private val savedUuidBytes = AirBeamProtocol.MiniV2.mobileSessionConfigCommand(savedUuid).copyOfRange(1, 17)

  // §3: 0x01 HasSavedSession -> [0x01, battery, uuid16, has_meas, filesize8]
  @Test
  fun has_saved_session_carries_the_session_uuid_and_file_size() {
    val status = byteArrayOf(0x01, 0x36) + savedUuidBytes + byteArrayOf(0x01) +
      byteArrayOf(0x10, 0x27, 0, 0, 0, 0, 0, 0) // 10 000 bytes, u64 LE
    assertEquals(DeviceReportedState.HasSavedSession(savedUuid, 10_000), DeviceReportedState.from(status))
  }

  @Test
  fun firmware_that_sends_no_file_size_reports_zero() {
    val status = byteArrayOf(0x01, 0x36) + savedUuidBytes + byteArrayOf(0x01)
    assertEquals(DeviceReportedState.HasSavedSession(savedUuid, 0), DeviceReportedState.from(status))
  }
  // §3: 0x00 Idle -> [0x00, battery_u8]
  @Test
  fun idle_opcode_parses_to_Idle() {
    val status = byteArrayOf(0x00, 0x36) // battery 54%
    assertEquals(DeviceReportedState.Idle, DeviceReportedState.from(status))
  }

  // §3: 0x01 HasSavedSession -> [0x01, battery, uuid16, has_meas, filesize8]
  @Test
  fun has_saved_session_opcode_parses_to_HasSavedSession() {
    val status = byteArrayOf(0x01, 0x36) + ByteArray(25) // rest is payload we ignore
    assertEquals(DeviceReportedState.HasSavedSession, DeviceReportedState.from(status))
  }

  // §3: 0x02 Running -> [0x02, battery, uuid16]
  @Test
  fun running_opcode_parses_to_Running() {
    val status = byteArrayOf(0x02, 0x36) + ByteArray(16)
    assertEquals(DeviceReportedState.Running, DeviceReportedState.from(status))
  }

  @Test
  fun empty_status_parses_to_null() {
    assertNull(DeviceReportedState.from(byteArrayOf()))
  }

  // 0x03 ReadyToSync is a real opcode but a sync-flow status, NOT a connection state -> null
  @Test
  fun unknown_or_non_state_opcode_parses_to_null() {
    assertNull(DeviceReportedState.from(byteArrayOf(0x03, 0x00)))
    assertNull(DeviceReportedState.from(byteArrayOf(0xFF.toByte())))
  }
}