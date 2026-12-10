package pl.llp.aircasting.bluetooth.storage

import co.touchlab.kermit.Logger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.protocol.AirBeamProtocol.MiniV2
import kotlin.time.Duration

/** What a storage download yields, in order. Always ends with one [Finished] or one [Failed]. */
sealed interface StorageEvent {
  // AirBeam3 and Mini V1, from V1StorageParser.
  data class StepStarted(val step: StorageStep, val reportedCount: Int) : StorageEvent
  data class Record(val step: StorageStep, val record: StoredRecord) : StorageEvent
  data class Corrupt(val step: StorageStep, val line: String) : StorageEvent

  // Mini V2.
  /** `ReadyToSync`: the bytes about to stream; progress counts against it. */
  data class SizeReported(val fileSizeBytes: Long) : StorageEvent
  /** One Sync indication: [records] stored measurements, a PM1 and a PM2.5 reading each. */
  data class Readings(val readings: List<SensorReading>, val records: Int) : StorageEvent

  data object Finished : StorageEvent
  data class Failed(val reason: DownloadFailure) : StorageEvent
}

enum class DownloadFailure {
  /** Nothing arrived for the idle timeout. */
  Timeout,
  /** The link dropped, or a write to the device failed. */
  LinkLost,
  /** Mini V2 answered Nack (`0x06 SyncFailed`); it keeps its storage. */
  Rejected,
  /** The device keeps no storage the app can read (AirBeam2). */
  Unsupported,
}

/** One notification of a storage download, as the transport received it. */
sealed interface StoragePacket {
  /** V1 `ffde`: a step header or the end marker. */
  data class V1Metadata(val text: String) : StoragePacket
  /** V1 `ffdf`: up to four CSV lines. */
  data class V1Lines(val text: String) : StoragePacket
  /** V2 Status `ReadyToSync`. */
  data class V2Size(val fileSizeBytes: Long) : StoragePacket
  /** V2 Sync indication. */
  class V2Chunk(val bytes: ByteArray) : StoragePacket
  data class V2Response(val response: MiniV2.CommandResponse) : StoragePacket
}

/**
 * Turns the packets of one download into [StorageEvent]s and decides how it ends: the device's
 * end marker gives [StorageEvent.Finished]. No packet for [idleTimeout], or packets that stop
 * without an end marker (link gone, failed write), give [StorageEvent.Failed].
 */
fun Flow<StoragePacket>.toStorageEvents(device: AirBeamDevice, idleTimeout: Duration): Flow<StorageEvent> = flow {
  val v1 by lazy { V1StorageParser(device) }
  fun eventsOf(packet: StoragePacket): List<StorageEvent> = when (packet) {
    is StoragePacket.V1Metadata -> v1.onMetadata(packet.text)
    is StoragePacket.V1Lines -> v1.onData(packet.text)
    is StoragePacket.V2Size -> listOf(StorageEvent.SizeReported(packet.fileSizeBytes))
    is StoragePacket.V2Chunk -> MiniV2.parseSyncChunk(packet.bytes)
      .let { listOf(StorageEvent.Readings(it, records = it.size / 2)) }
    is StoragePacket.V2Response -> when (packet.response) {
      MiniV2.CommandResponse.Ready -> listOf(StorageEvent.Finished)
      is MiniV2.CommandResponse.Nack -> listOf(StorageEvent.Failed(DownloadFailure.Rejected))
      else -> emptyList()
    }
  }

  coroutineScope {
    val packets = this@toStorageEvents
      .catch { Logger.withTag("StorageDownload").w(it) { "Storage packets stopped" } }
      .produceIn(this)
    var end: StorageEvent? = null
    while (end == null) {
      val next = withTimeoutOrNull(idleTimeout) { packets.receiveCatching() }
      val packet = next?.getOrNull()
      when {
        next == null -> end = StorageEvent.Failed(DownloadFailure.Timeout)
        packet == null -> end = StorageEvent.Failed(DownloadFailure.LinkLost)
        else -> for (event in eventsOf(packet)) {
          if (event is StorageEvent.Finished || event is StorageEvent.Failed) {
            end = event
            break
          }
          emit(event)
        }
      }
    }
    emit(end)
    packets.cancel() // stop listening: the device has nothing more for this download
  }
}