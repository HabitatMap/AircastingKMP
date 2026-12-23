package pl.llp.aircasting.bluetooth.storage

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.protocol.AirBeamProtocol.MiniV2.CommandResponse
import pl.llp.aircasting.bluetooth.protocol.AirBeamProtocol.MiniV2.NackErrorCode
import pl.llp.aircasting.bluetooth.storage.StoragePacket.V1Lines
import pl.llp.aircasting.bluetooth.storage.StoragePacket.V1Metadata
import pl.llp.aircasting.bluetooth.storage.StoragePacket.V2Chunk
import pl.llp.aircasting.bluetooth.storage.StoragePacket.V2Response
import pl.llp.aircasting.bluetooth.storage.StoragePacket.V2Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class StorageDownloadTest {
  private val ab3Line = "767,e2c2e5b0,01/06/2023,11:19:37,50.0582475,19.9261414,73,23,296,50,1,2,3\r\n"
  private val idle = 30.seconds

  /** Packets from a link that stays up after them, as a real one does. */
  private fun linkSending(vararg packets: StoragePacket): Flow<StoragePacket> = flow {
    packets.forEach { emit(it) }
    awaitCancellation()
  }

  private suspend fun Flow<StoragePacket>.events(device: AirBeamDevice = AirBeamDevice.AirBeam3) =
    toStorageEvents(device, idle).toList()

  @Test
  fun a_v1_download_ends_at_the_end_marker() = runTest {
    val events = linkSending(V1Metadata("BLE Entry Count: 1"), V1Lines(ab3Line), V1Metadata("SD_SYNC_FINISH")).events()
    assertEquals(
      listOf(StorageEvent.StepStarted::class, StorageEvent.Record::class, StorageEvent.Finished::class),
      events.map { it::class },
    )
  }

  @Test
  fun nothing_after_the_end_marker_is_read() = runTest {
    val events = linkSending(V1Metadata("BLE Entry Count: 1"), V1Metadata("SD_SYNC_FINISH"), V1Lines(ab3Line)).events()
    assertEquals(StorageEvent.Finished, events.last())
  }

  @Test
  fun a_device_that_goes_quiet_fails_after_the_idle_timeout() = runTest {
    val events = linkSending(V1Metadata("BLE Entry Count: 1")).events()
    assertEquals(StorageEvent.Failed(DownloadFailure.Timeout), events.last())
    assertEquals(idle.inWholeMilliseconds, currentTime)
  }

  @Test
  fun the_idle_timeout_restarts_with_every_packet() = runTest {
    val slow = flow {
      emit(V1Metadata("BLE Entry Count: 1"))
      delay(20.seconds)
      emit(V1Lines(ab3Line))
      delay(20.seconds)
      emit(V1Metadata("SD_SYNC_FINISH"))
      awaitCancellation()
    }
    assertEquals(StorageEvent.Finished, slow.events().last())
  }

  @Test
  fun packets_that_stop_without_an_end_marker_mean_the_link_was_lost() = runTest {
    val events = flowOf(V1Metadata("BLE Entry Count: 1")).events()
    assertEquals(StorageEvent.Failed(DownloadFailure.LinkLost), events.last())
  }

  @Test
  fun a_failed_write_ends_the_download_as_link_lost_instead_of_throwing() = runTest {
    val failing = flow<StoragePacket> { throw IllegalStateException("write failed") }
    assertEquals(listOf<StorageEvent>(StorageEvent.Failed(DownloadFailure.LinkLost)), failing.events())
  }

  @Test
  fun a_mini_v2_download_reports_the_size_then_readings_and_finishes_at_ready() = runTest {
    // [count 1, 2 B padding, ts 1 700 000 000 u32 LE, pm1 11 u16 LE, pm2.5 12 u16 LE]
    val chunk = byteArrayOf(1, 0, 0, 0x00, 0xF1.toByte(), 0x53, 0x65, 11, 0, 12, 0)
    val events = linkSending(
      V2Response(CommandResponse.Ack), V2Size(13), V2Chunk(chunk), V2Response(CommandResponse.Ready),
    ).events(AirBeamDevice.Mini.V2)
    val at = Instant.fromEpochSeconds(1_700_000_000)
    val readings = listOf(
      SensorReading("AirBeamMini-PM1", "µg/m³", 11.0, at),
      SensorReading("AirBeamMini-PM2.5", "µg/m³", 12.0, at),
    )
    assertEquals(
      listOf(StorageEvent.SizeReported(13), StorageEvent.Readings(readings, records = 1), StorageEvent.Finished),
      events,
    )
  }

  @Test
  fun a_mini_v2_nack_fails_the_download_as_rejected() = runTest {
    val events = linkSending(V2Response(CommandResponse.Nack(NackErrorCode.SyncFailed))).events(AirBeamDevice.Mini.V2)
    assertEquals(listOf<StorageEvent>(StorageEvent.Failed(DownloadFailure.Rejected)), events)
  }
}