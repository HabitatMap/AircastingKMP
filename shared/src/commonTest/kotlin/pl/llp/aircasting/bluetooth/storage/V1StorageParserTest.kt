package pl.llp.aircasting.bluetooth.storage

import kotlinx.datetime.LocalDateTime
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.domain.GeoLocation
import kotlin.test.Test
import kotlin.test.assertEquals

class V1StorageParserTest {
  private val ab3Line = "767,e2c2e5b0,01/06/2023,11:19:37,50.0582475,19.9261414,73,23,296,50,1,2,3\n"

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
    val events = parser.onData("d90ce4d3\n09/15/2023,09:52:48,11,12\n")
    val expected = StoredRecord(
      sessionUuid = "d90ce4d3",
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
  fun a_line_with_the_wrong_field_count_is_corrupt() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 1")
    assertEquals(listOf(StorageEvent.Corrupt(StorageStep.Mobile, "767,e2c2e5b0,01/06")), parser.onData("767,e2c2e5b0,01/06\n"))
  }

  @Test
  fun a_line_with_an_impossible_date_is_corrupt() {
    val parser = V1StorageParser(AirBeamDevice.Mini.V1)
    parser.onMetadata("BLE Entry Count: 1")
    val events = parser.onData("d90ce4d3\n13/45/2023,09:52:48,11,12\n")
    assertEquals(listOf(StorageEvent.Corrupt(StorageStep.Mobile, "13/45/2023,09:52:48,11,12")), events)
  }

  @Test
  fun a_value_that_is_not_a_number_drops_only_that_reading() {
    val parser = V1StorageParser(AirBeamDevice.Mini.V1)
    parser.onMetadata("BLE Entry Count: 1")
    val record = (parser.onData("d90ce4d3\n09/15/2023,09:52:48,x,12\n").single() as StorageEvent.Record).record
    assertEquals(listOf("AirBeamMini-PM2.5"), record.readings.map { it.sensorName })
  }

  @Test
  fun a_line_split_across_notifications_is_one_record() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 1")
    assertEquals(emptyList(), parser.onData(ab3Line.take(30)))
    assertEquals(1, parser.onData(ab3Line.drop(30)).filterIsInstance<StorageEvent.Record>().size)
  }

  @Test
  fun the_next_header_closes_an_unterminated_line_in_the_step_it_belongs_to() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 1")
    parser.onData(ab3Line.trimEnd())
    val events = parser.onMetadata("WiFi Entry Count: 0")
    assertEquals(StorageStep.Mobile, (events[0] as StorageEvent.Record).step)
    assertEquals(StorageEvent.StepStarted(StorageStep.FixedWifi, 0), events[1])
  }

  @Test
  fun the_finish_marker_closes_an_unterminated_line_before_finishing() {
    val parser = V1StorageParser(AirBeamDevice.AirBeam3)
    parser.onMetadata("BLE Entry Count: 1")
    parser.onData(ab3Line.trimEnd())
    val events = parser.onMetadata("SD_SYNC_FINISH")
    assertEquals(2, events.size)
    assertEquals(StorageEvent.Finished, events.last())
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