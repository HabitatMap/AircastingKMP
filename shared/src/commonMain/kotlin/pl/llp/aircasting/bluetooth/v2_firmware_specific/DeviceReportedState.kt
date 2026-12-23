package pl.llp.aircasting.bluetooth.v2_firmware_specific

import pl.llp.aircasting.bluetooth.protocol.AirBeamProtocol.MiniV2
import kotlin.uuid.Uuid

sealed interface DeviceReportedState {
  data object Idle : DeviceReportedState

  /** A session the phone hasn't synced. [fileSizeBytes] is 0 from firmware that doesn't send it. */
  data class HasSavedSession(
    val sessionUuid: Uuid,
    val fileSizeBytes: Long,
    val hasMeasurements: Boolean = true,
  ) : DeviceReportedState

  data object Running : DeviceReportedState

  companion object {
    fun from(status: ByteArray): DeviceReportedState? = when (status.firstOrNull()) {
      0x00.toByte() -> Idle
      0x01.toByte() -> (MiniV2.StatusNotification.parse(status) as? MiniV2.StatusNotification.HasSavedSession)
        ?.let { HasSavedSession(MiniV2.uuidFromLittleEndian(it.sessionUuid), it.fileSize, it.hasMeasurements) }
      0x02.toByte() -> Running
      else -> null // empty, ReadyToSync(0x03), or unknown
    }
  }
}