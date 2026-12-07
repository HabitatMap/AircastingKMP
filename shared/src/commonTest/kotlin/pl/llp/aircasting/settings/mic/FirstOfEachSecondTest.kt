package pl.llp.aircasting.settings.mic

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class FirstOfEachSecondTest {
  /** Each read moves time on by one 100 ms mic block. */
  private class BlockClock(private var now: Instant) : Clock {
    override fun now() = now.also { now += 100.milliseconds }
  }

  @Test
  fun `keeps only the first block of each second`() = runTest {
    val clock = BlockClock(Instant.fromEpochSeconds(1_000, 800_000_000))
    val blocks = flowOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0, 11.0, 12.0, 13.0, 14.0)

    // Second 1000 holds blocks 1 and 2, second 1001 blocks 3 to 12, second 1002 the rest.
    assertEquals(listOf(1.0, 3.0, 13.0), blocks.firstOfEachSecond(clock).map { it.second }.toList())
  }

  @Test
  fun `stamps each reading with the time it was kept`() = runTest {
    val start = Instant.fromEpochSeconds(1_000, 950_000_000)
    val kept = flowOf(1.0, 2.0).firstOfEachSecond(BlockClock(start)).toList()

    assertEquals(listOf(start to 1.0, start + 100.milliseconds to 2.0), kept)
  }
}
