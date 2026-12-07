package pl.llp.aircasting.bluetooth.storage

/**
 * Legacy `SDCardCSVFileChecker`: a step fails when more than 20% of the lines the firmware said
 * it would send came through corrupt. A failed step means the device storage must not be cleared.
 */
class CorruptionGate {
  private val reported = mutableMapOf<StorageStep, Int>()
  private val corrupt = mutableMapOf<StorageStep, Int>()

  fun observe(event: StorageEvent) {
    when (event) {
      is StorageEvent.StepStarted -> reported[event.step] = event.reportedCount
      is StorageEvent.Corrupt -> corrupt[event.step] = (corrupt[event.step] ?: 0) + 1
      else -> Unit
    }
  }

  val failedSteps: Set<StorageStep>
    get() = corrupt.filter { (step, count) -> count > (reported[step] ?: 0) * MAX_CORRUPT_SHARE }.keys

  private companion object {
    const val MAX_CORRUPT_SHARE = 0.2
  }
}