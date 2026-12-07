package pl.llp.aircasting.data.network.upload

import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.io.writeFloat
import kotlin.time.Instant

data class FixedFrame(val time: Instant, val sensorTypeId: Int, val value: Double)

/** Body of `POST /api/v3/fixed_sessions/{uuid}/measurements`: the mobile envelope with 9-byte frames. */
object FixedMeasurementPayload {
  const val MaxFrames = 6000

  fun encode(frames: List<FixedFrame>): ByteArray {
    require(frames.isNotEmpty()) { "No frames — time sync sends an empty body instead" }
    require(frames.size <= MaxFrames) { "${frames.size} frames, server accepts at most $MaxFrames" }

    val buffer = Buffer()
    buffer.writeByte(0xAB.toByte())
    buffer.writeByte(0xBA.toByte())
    buffer.writeShort(frames.size.toShort())
    frames.forEach { frame ->
      require(frame.sensorTypeId in 1..255) { "sensor_type_id ${frame.sensorTypeId} is not a uint8 id" }
      buffer.writeInt(frame.time.epochSeconds.toInt())
      buffer.writeByte(frame.sensorTypeId.toByte())
      buffer.writeFloat(frame.value.toFloat())
    }
    val body = buffer.readByteArray()
    return body + body.fold(0) { checksum, byte -> checksum xor byte.toInt() }.toByte()
  }
}