package pl.llp.aircasting.bluetooth.storage

import kotlin.test.Test
import kotlin.test.assertEquals

class CorruptionGateTest {
  private val gate = CorruptionGate()

  private fun corrupt(step: StorageStep, times: Int) =
    repeat(times) { gate.observe(StorageEvent.Corrupt(step, "bad")) }

  @Test
  fun exactly_20_percent_corrupt_still_passes() {
    gate.observe(StorageEvent.StepStarted(StorageStep.Mobile, 10))
    corrupt(StorageStep.Mobile, 2)
    assertEquals(emptySet(), gate.failedSteps)
  }

  @Test
  fun more_than_20_percent_corrupt_fails_that_step_only() {
    gate.observe(StorageEvent.StepStarted(StorageStep.Mobile, 10))
    gate.observe(StorageEvent.StepStarted(StorageStep.FixedWifi, 10))
    corrupt(StorageStep.Mobile, 3)
    corrupt(StorageStep.FixedWifi, 1)
    assertEquals(setOf(StorageStep.Mobile), gate.failedSteps)
  }

  @Test
  fun a_step_without_corrupt_lines_passes_even_when_it_reported_zero() {
    gate.observe(StorageEvent.StepStarted(StorageStep.FixedCellular, 0))
    assertEquals(emptySet(), gate.failedSteps)
  }
}