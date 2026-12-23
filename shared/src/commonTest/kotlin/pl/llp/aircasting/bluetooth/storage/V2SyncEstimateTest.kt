package pl.llp.aircasting.bluetooth.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class V2SyncEstimateTest {
  @Test
  fun nothing_stored_takes_no_time() {
    assertEquals(Duration.ZERO, V2SyncEstimate.duration(0, mobileUnderOneMinute = false))
  }

  @Test
  fun twelve_bytes_per_measurement_by_default() {
    // 12 000 B / 12 = 1000 measurements, 34 indications, 4 point 08 s rounds up to 5
    assertEquals(5.seconds, V2SyncEstimate.duration(12_000, mobileUnderOneMinute = false))
  }

  @Test
  fun a_fast_mobile_session_packs_more_measurements_into_the_same_file() {
    // 12 000 B / 8 point 4 = 1429 measurements, 48 indications, 5 point 76 s rounds up to 6
    assertEquals(6.seconds, V2SyncEstimate.duration(12_000, mobileUnderOneMinute = true))
  }

  @Test
  fun a_tiny_file_still_estimates_one_second() {
    assertEquals(1.seconds, V2SyncEstimate.duration(12, mobileUnderOneMinute = false))
  }

  @Test
  fun a_large_file_is_over_the_confirmation_threshold() {
    // 360 000 B / 12 = 30 000 measurements, 1000 indications, 120 s
    val estimate = V2SyncEstimate.duration(360_000, mobileUnderOneMinute = false)
    assertEquals(120.seconds, estimate)
    assertEquals(true, estimate > V2SyncEstimate.ConfirmAbove)
  }

  @Test
  fun a_chunk_counts_its_on_disk_block_size() {
    assertEquals(245L, V2SyncEstimate.chunkBytes(30))
  }

  @Test
  fun percent_stays_below_100_until_ready() {
    assertEquals(50, V2SyncEstimate.percent(500, 1000))
    assertEquals(99, V2SyncEstimate.percent(1200, 1000))
    assertEquals(0, V2SyncEstimate.percent(500, 0))
  }
}