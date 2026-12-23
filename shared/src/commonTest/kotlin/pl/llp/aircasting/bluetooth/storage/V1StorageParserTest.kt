package pl.llp.aircasting.bluetooth.storage

import kotlinx.datetime.LocalDateTime
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.domain.GeoLocation
import kotlin.test.Test
import kotlin.test.assertEquals

class V1StorageParserTest {
  private val ab3Line = "767,e2c2e5b0,01/06/2023,11:19:37,50.0582475,19.9261414,73,23,296,50,1,2,3\r\n"
  private val miniUuid = "d90ce4d3-1111-2222-3333-444455556666"

  @Test
  fun maps_each_header_to_its_step_by_label() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    assertEquals(listOf(StorageEvent.StepStarted(StorageStep.Mobile, 12)), parser.onMetadata("BLE Entry Count: 12"))
    assertEquals(listOf(StorageEvent.StepStarted(StorageStep.FixedWifi, 3)), parser.onMetadata("WiFi Entry Count: 3"))
    assertEquals(listOf(StorageEvent.StepStarted(StorageStep.FixedCellular, 0)), parser.onMetadata("Cell Entry Count: 0"))
  }

  @Test
  fun a_mini_v1_that_never_sends_a_cell_header_still_finishes() {
    val parser = V1StorageParser(AirBeamDevice.Mini.V1)
    parser.onMetadata("BLE Entry Count: 0")
    parser.onMetadata("WiFi Entry Count: 0")
    assertEquals(listOf(StorageEvent.Finished), parser.onMetadata("SD_SYNC_FINISH"))
  }

  @Test
  fun parses_an_airbeam3_line_into_five_readings_with_its_location() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 1")
    val expected = StoredRecord(
      sessionUuid = "e2c2e5b0",
      wallClock = LocalDateTime(2023, 1, 6, 11, 19, 37),
      location = GeoLocation(50.0582475, 19.9261414),
      readings = listOf(
        SensorReading("AirBeam3-F", "F", 73.0, null),
        SensorReading("AirBeam3-RH", "%", 50.0, null),
        SensorReading("AirBeam3-PM1", "µg/m³", 1.0, null),
        SensorReading("AirBeam3-PM2.5", "µg/m³", 2.0, null),
        SensorReading("AirBeam3-PM10", "µg/m³", 3.0, null),
      ),
    )
    assertEquals(listOf(StorageEvent.Record(StorageStep.Mobile, expected)), parser.onData(ab3Line))
  }

  @Test
  fun mini_v1_data_lines_take_the_uuid_from_the_line_before_them() {
    val parser = V1StorageParser(AirBeamDevice.Mini.V1)
    parser.onMetadata("WiFi Entry Count: 1")
    val events = parser.onData("$miniUuid\r\n09/15/2023,09:52:48,11,12\r\n")
    val expected = StoredRecord(
      sessionUuid = miniUuid,
      wallClock = LocalDateTime(2023, 9, 15, 9, 52, 48),
      location = null,
      readings = listOf(
        SensorReading("AirBeamMini-PM1", "µg/m³", 11.0, null),
        SensorReading("AirBeamMini-PM2.5", "µg/m³", 12.0, null),
      ),
    )
    assertEquals(listOf(StorageEvent.Record(StorageStep.FixedWifi, expected)), events)
  }

  @Test
  fun a_batch_of_four_lines_gives_four_records() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 4")
    assertEquals(4, parser.onData(ab3Line.repeat(4)).filterIsInstance<StorageEvent.Record>().size)
  }

  @Test
  fun the_empty_lines_padding_the_last_batch_are_skipped() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 1")
    assertEquals(1, parser.onData(ab3Line + "\r\n\r\n\r\n").size)
  }

  @Test
  fun a_notification_cut_by_the_mtu_loses_only_its_last_line() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 5")
    val cut = parser.onData(ab3Line.repeat(3) + ab3Line.take(30))
    assertEquals(3, cut.filterIsInstance<StorageEvent.Record>().size)
    assertEquals(1, cut.filterIsInstance<StorageEvent.Corrupt>().size)
    assertEquals(1, parser.onData(ab3Line).filterIsInstance<StorageEvent.Record>().size)
  }

  @Test
  fun a_mini_v1_uuid_cut_by_the_mtu_is_corrupt_and_takes_no_lines() {
    val parser = V1StorageParser(AirBeamDevice.Mini.V1)
    parser.onMetadata("BLE Entry Count: 1")
    val events = parser.onData("${miniUuid.take(20)}\r\n09/15/2023,09:52:48,11,12\r\n")
    assertEquals(2, events.filterIsInstance<StorageEvent.Corrupt>().size)
  }

  @Test
  fun a_line_with_the_wrong_field_count_is_corrupt() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 1")
    assertEquals(listOf(StorageEvent.Corrupt(StorageStep.Mobile, "767,e2c2e5b0,01/06")), parser.onData("767,e2c2e5b0,01/06\r\n"))
  }

  @Test
  fun a_line_with_an_impossible_date_is_corrupt() {
    val parser = V1StorageParser(AirBeamDevice.Mini.V1)
    parser.onMetadata("BLE Entry Count: 1")
    val events = parser.onData("$miniUuid\r\n13/45/2023,09:52:48,11,12\r\n")
    assertEquals(listOf(StorageEvent.Corrupt(StorageStep.Mobile, "13/45/2023,09:52:48,11,12")), events)
  }

  @Test
  fun a_value_that_is_not_a_number_drops_only_that_reading() {
    val parser = V1StorageParser(AirBeamDevice.Mini.V1)
    parser.onMetadata("BLE Entry Count: 1")
    val record = (parser.onData("$miniUuid\r\n09/15/2023,09:52:48,x,12\r\n").single() as StorageEvent.Record).record
    assertEquals(listOf("AirBeamMini-PM2.5"), record.readings.map { it.sensorName })
  }

  @Test
  fun lines_of_a_file_we_do_not_import_are_ignored() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("Cell Entry Count: 0")
    assertEquals(emptyList(), parser.onMetadata("Burst Entry Count: 2"))
    assertEquals(emptyList(), parser.onData(ab3Line))
  }

  @Test
  fun lines_before_the_first_header_are_ignored() {
    assertEquals(emptyList(), V1StorageParser(AirBeamDevice.AirBeam3).onData(ab3Line))
  }

  @Test
  fun metadata_that_is_neither_a_header_nor_the_finish_marker_is_ignored() {
    assertEquals(emptyList(), V1StorageParser(AirBeamDevice.AirBeam3).onMetadata("SD_DELETE_FINISH"))
  }
}