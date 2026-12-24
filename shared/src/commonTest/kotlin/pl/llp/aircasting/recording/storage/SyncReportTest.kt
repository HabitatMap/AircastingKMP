package pl.llp.aircasting.recording.storage

import kotlinx.datetime.LocalDateTime
import pl.llp.aircasting.bluetooth.storage.StorageEvent
import pl.llp.aircasting.bluetooth.storage.StorageStep
import pl.llp.aircasting.bluetooth.storage.StoredRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SyncReportTest {
  private val time = TestTimeSource()
  private val record = StoredRecord("s1", LocalDateTime(2023, 1, 6, 11, 19, 37), location = null, readings = emptyList())

  @Test
  fun `a V1 sync tells the lines that came from the lines the AirBeam announced`() {
    val report = SyncReport(estimate = null, timeSource = time)
    report.observe(StorageEvent.StepStarted(StorageStep.Mobile, 4))
    repeat(2) { report.observe(StorageEvent.Record(StorageStep.Mobile, record)) }
    report.observe(StorageEvent.Corrupt(StorageStep.Mobile, "767,s1,01/06"))
    report.observe(StorageEvent.StepStarted(StorageStep.FixedWifi, 0))
    time += 65.seconds
    report.observe(StorageEvent.Finished)
    report.mobile = MobileImportCount(stored = 5, alreadyHere = 3, skipped = 2)
    report.fixedQueued = 7
    report.fixedLeft = 1
    time += 5.seconds

    assertEquals(
      "KeptCorrupted in 1m 10s, download 1m 5s; " +
        "Mobile 3 of 4 lines, 1 corrupt; FixedWifi 0 of 0 lines, 0 corrupt; first corrupt line: 3 fields, 12 characters; " +
        "mobile readings: 5 stored, 3 already here, 2 skipped; fixed readings: 7 queued, 1 left",
      report.line("KeptCorrupted"),
    )
  }

  @Test
  fun `a Mini V2 sync tells bytes and how good the estimate was`() {
    val report = SyncReport(estimate = 4.seconds, timeSource = time)
    report.observe(StorageEvent.SizeReported(26))
    report.observe(StorageEvent.Readings(emptyList(), records = 1))
    time += 9.seconds
    report.observe(StorageEvent.Finished)

    assertEquals(
      "Cleared in 9s, download 9s, estimated 4s; 13 of 26 bytes; " +
        "mobile readings: 0 stored, 0 already here, 0 skipped; fixed readings: 0 queued",
      report.line("Cleared"),
    )
  }

  @Test
  fun `a download that never ended says so`() {
    val report = SyncReport(estimate = null, timeSource = time)
    time += 2.seconds

    assertEquals(
      "Interrupted in 2s, download not finished; " +
        "mobile readings: 0 stored, 0 already here, 0 skipped; fixed readings: 0 queued",
      report.line("Interrupted"),
    )
  }

  /** An AirBeam3 line holds the place it was measured at. */
  @Test
  fun `the text of a corrupt line stays out`() {
    val report = SyncReport(estimate = null, timeSource = time)
    report.observe(StorageEvent.Corrupt(StorageStep.Mobile, "767,s1,01/06/2023,11:19:37,50.0582475,19.92"))

    assertFalse("50.05" in report.line("Cleared"))
  }
}
