package pl.llp.aircasting.bluetooth.storage

import kotlin.math.ceil
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Mini V2 storage sync timing. Legacy `AirbeamSyncingController.calculateEstimatedSyncTimeSeconds`. */
object V2SyncEstimate {
  /** Above this the user is asked before the sync starts (legacy `V2SyncConfirmationRequestedEvent`). */
  val ConfirmAbove: Duration = 30.seconds

  /**
   * [fileSizeBytes] from `HasSavedSession` / `ReadyToSync`. [mobileUnderOneMinute]: the stored
   * session is mobile with an interval under 60 s, which stores more compactly per measurement.
   */
  fun duration(fileSizeBytes: Long, mobileUnderOneMinute: Boolean): Duration {
    if (fileSizeBytes <= 0) return Duration.ZERO
    val bytesPerMeasurement = if (mobileUnderOneMinute) 8.4 else 12.0
    val measurements = ceil(fileSizeBytes / bytesPerMeasurement)
    val indications = ceil(measurements / RECORDS_PER_INDICATION)
    return max(1.0, ceil(indications * SECONDS_PER_INDICATION)).seconds
  }

  /** Bytes one sync chunk stands for in `file_size`: its on-disk block `[AB BA count records xor]`. */
  fun chunkBytes(records: Int): Long = 5L + 8L * records

  /** 0..99 while records still stream; the caller shows 100 only after `Ready`. */
  fun percent(receivedBytes: Long, fileSizeBytes: Long): Int =
    if (fileSizeBytes <= 0) 0 else (receivedBytes * 100 / fileSizeBytes).toInt().coerceIn(0, 99)

  private const val RECORDS_PER_INDICATION = 30.0
  /** Legacy: "Calibrated 120 ms per indicate call". */
  private const val SECONDS_PER_INDICATION = 0.12
}