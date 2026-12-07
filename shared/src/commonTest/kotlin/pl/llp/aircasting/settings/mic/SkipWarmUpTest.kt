package pl.llp.aircasting.settings.mic

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class SkipWarmUpTest {
  /** The first read is the collection start; each later one is a 100 ms mic block on. */
  private class BlockClock : Clock {
    private var now = Instant.fromEpochSeconds(1_000)
    override fun now() = now.also { now += 100.milliseconds }
  }

  @Test
  fun `drops the readings of the first second while the mic settles`() = runTest {
    // Read at 100 ms to 1200 ms after the start: the ones before 1000 ms are dropped.
    val blocks = flowOf(-95.0, -90.0, -80.0, -60.0, -45.0, -40.0, -40.0, -41.0, -42.0, -43.0, -44.0, -45.0)

    assertEquals(listOf(-43.0, -44.0, -45.0), blocks.skipWarmUp(BlockClock()).toList())
  }
}
