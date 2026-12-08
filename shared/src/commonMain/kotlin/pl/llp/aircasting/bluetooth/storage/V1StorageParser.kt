package pl.llp.aircasting.bluetooth.storage

import kotlinx.datetime.LocalDateTime
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.domain.GeoLocation

/** Which file on the SD card a line came from. The header's label says which. */
enum class StorageStep(val isFixed: Boolean) {
  Mobile(isFixed = false),
  FixedWifi(isFixed = true),
  FixedCellular(isFixed = true),
}

/** One stored line: a set of readings sharing a session, a time and (AB3 only) a place. */
data class StoredRecord(
  val sessionUuid: String,
  /** Device wall clock, phone-local at configure time; the importer picks the zone. */
  val wallClock: LocalDateTime,
  val location: GeoLocation?,
  val readings: List<SensorReading>,
)

sealed interface StorageEvent {
  data class StepStarted(val step: StorageStep, val reportedCount: Int) : StorageEvent
  data class Record(val step: StorageStep, val record: StoredRecord) : StorageEvent
  data class Corrupt(val step: StorageStep, val line: String) : StorageEvent
  data object Finished : StorageEvent
}

/**
 * Reads the V1 SD-card download (AirBeam3 and Mini V1): step headers and the end marker on the
 * config characteristic ([onMetadata]), CSV text on the sync characteristic ([onData]).
 * Feed both in arrival order. Legacy: `SDCardReader`, `*SDCardFileService`, `*CSVLineParameterHandler`.
 */
class V1StorageParser(device: AirBeamDevice) {
  private val layout = when (device) {
    AirBeamDevice.AirBeam3 -> AirBeam3Layout
    AirBeamDevice.Mini.V1 -> MiniV1Layout()
    else -> error("$device has no SD-card sync")
  }
  /** Null before the first header, and inside a file we don't import (AB3's `Burst`). */
  private var step: StorageStep? = null

  fun onMetadata(text: String): List<StorageEvent> {
    val message = text.trim()
    if (message == SYNC_FINISHED) return listOf(StorageEvent.Finished)
    val header = message.substringBefore(':')
    if (!header.contains("Count")) return emptyList()
    step = stepFor(header)
    val current = step ?: return emptyList()
    val count = message.substringAfterLast(':').trim().toIntOrNull() ?: 0
    return listOf(StorageEvent.StepStarted(current, count))
  }

  /**
   * One `ffdf` notification. The firmware starts each one at a line start and ends every line
   * with \r\n, so a line never continues into the next notification. A too-small MTU cuts the
   * end off instead; the cut line comes out corrupt.
   */
  fun onData(notification: String): List<StorageEvent> {
    val current = step ?: return emptyList()
    return notification.split('\n')
      .map { it.trim() }
      .filter { it.isNotEmpty() } // the firmware pads the last batch of a file with empty lines
      .mapNotNull { line ->
        when (val row = layout.parse(line)) {
          Row.Skip -> null
          Row.Corrupt -> StorageEvent.Corrupt(current, line)
          is Row.Parsed -> StorageEvent.Record(current, row.record)
        }
      }
  }

  private companion object {
    const val SYNC_FINISHED = "SD_SYNC_FINISH"

    fun stepFor(header: String): StorageStep? = when {
      header.contains("BLE") -> StorageStep.Mobile
      header.contains("WiFi") -> StorageStep.FixedWifi
      header.contains("Cell") -> StorageStep.FixedCellular
      else -> null
    }
  }
}

private sealed interface Row {
  data class Parsed(val record: StoredRecord) : Row
  data object Corrupt : Row
  /** A line that carries no measurement (Mini V1's session uuid line). */
  data object Skip : Row
}

private fun interface Layout {
  fun parse(line: String): Row
}

private const val PM_UNIT = "µg/m³"

/** `index,uuid,MM/dd/yyyy,HH:mm:ss,lat,lng,F,C,K,RH,PM1,PM2.5,PM10` — legacy `AB3CSVLineParameterHandler`. */
private object AirBeam3Layout : Layout {
  private val columns = listOf(
    6 to ("AirBeam3-F" to "F"),
    9 to ("AirBeam3-RH" to "%"),
    10 to ("AirBeam3-PM1" to PM_UNIT),
    11 to ("AirBeam3-PM2.5" to PM_UNIT),
    12 to ("AirBeam3-PM10" to PM_UNIT),
  )

  override fun parse(line: String): Row {
    val fields = line.split(',')
    if (fields.size != 13) return Row.Corrupt
    val time = wallClock(fields[2], fields[3]) ?: return Row.Corrupt
    val lat = fields[4].toDoubleOrNull()
    val lng = fields[5].toDoubleOrNull()
    return Row.Parsed(
      StoredRecord(
        sessionUuid = fields[1],
        wallClock = time,
        location = if (lat != null && lng != null) GeoLocation(lat, lng) else null,
        readings = readings(fields, columns),
      )
    )
  }
}

/** A uuid line, then `MM/dd/yyyy,HH:mm:ss,PM1,PM2.5` lines — legacy `ABMiniCSVLineParameterHandler`. */
private class MiniV1Layout : Layout {
  private var sessionUuid: String? = null
  private val columns = listOf(
    2 to ("AirBeamMini-PM1" to PM_UNIT),
    3 to ("AirBeamMini-PM2.5" to PM_UNIT),
  )
  private companion object {
    const val UUID_LENGTH = 36
  }

  override fun parse(line: String): Row {
    val fields = line.split(',')
    if (fields.size == 1) {
      // A uuid cut short by the MTU must not become a session; its lines wait for the next uuid.
      sessionUuid = line.takeIf { it.length == UUID_LENGTH }
      return if (sessionUuid == null) Row.Corrupt else Row.Skip
    }
    val uuid = sessionUuid ?: return Row.Corrupt
    if (fields.size != 4) return Row.Corrupt
    val time = wallClock(fields[0], fields[1]) ?: return Row.Corrupt
    return Row.Parsed(StoredRecord(uuid, time, location = null, readings = readings(fields, columns)))
  }
}

/** A value that isn't a number drops just that reading, as in legacy. */
private fun readings(fields: List<String>, columns: List<Pair<Int, Pair<String, String>>>) =
  columns.mapNotNull { (index, stream) ->
    fields[index].toDoubleOrNull()?.let { SensorReading(stream.first, stream.second, it, measuredAt = null) }
  }

/** `MM/dd/yyyy` + `HH:mm:ss`; null when either isn't a real date or time. */
private fun wallClock(date: String, time: String): LocalDateTime? {
  val d = date.split('/').map { it.toIntOrNull() ?: return null }
  val t = time.split(':').map { it.toIntOrNull() ?: return null }
  if (d.size != 3 || t.size != 3) return null
  return try {
    LocalDateTime(d[2], d[0], d[1], t[0], t[1], t[2])
  } catch (_: IllegalArgumentException) {
    null
  }
}