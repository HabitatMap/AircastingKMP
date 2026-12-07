package pl.llp.aircasting.data.network.upload

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Instant

class FixedMeasurementPayloadTest {
  private val frame = FixedFrame(
    time = Instant.parse("2024-01-01T00:00:00Z"), // 1704067200 = 0x65920080
    sensorTypeId = 3,
    value = 12.5,                                  // float32 0x41480000
  )

  @Test
  fun encodes_a_single_frame_byte_for_byte() {
    val expected = bytes(
      0xAB, 0xBA,             // magic
      0x00, 0x01,             // count = 1
      0x65, 0x92, 0x00, 0x80, // timestamp, uint32 BE
      0x03,                   // sensor_type_id
      0x41, 0x48, 0x00, 0x00, // value, float32 BE
      0x6D,                   // XOR checksum
    )
    assertContentEquals(expected, FixedMeasurementPayload.encode(listOf(frame)))
  }

  @Test
  fun every_frame_is_9_bytes() {
    assertEquals(4 + 6000 * 9 + 1, FixedMeasurementPayload.encode(List(6000) { frame }).size)
  }

  @Test
  fun refuses_more_frames_than_the_server_accepts() {
    assertFailsWith<IllegalArgumentException> { FixedMeasurementPayload.encode(List(6001) { frame }) }
  }

  @Test
  fun refuses_an_empty_batch() {
    assertFailsWith<IllegalArgumentException> { FixedMeasurementPayload.encode(emptyList()) }
  }

  private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}