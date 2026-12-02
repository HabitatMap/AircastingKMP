package pl.llp.aircasting.ui.chart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WindowStatsTest {
  private fun points(vararg ys: Pair<Double, Double>) = ys.map { (x, y) -> ChartPoint(x, y) }

  @Test
  fun `counts only the readings inside the visible range`() {
    // 100 and 0 sit just outside: the chart draws them as the line's edge neighbours, but they aren't on screen.
    val points = points(0.0 to 100.0, 10.0 to 4.0, 20.0 to 8.0, 30.0 to 6.0, 40.0 to 0.0)

    assertEquals(WindowStats(avg = 6, min = 4, max = 8), windowStats(points, 5.0..35.0))
  }

  @Test
  fun `includes readings exactly on either edge`() {
    val points = points(10.0 to 2.0, 20.0 to 4.0, 30.0 to 6.0)

    assertEquals(WindowStats(avg = 4, min = 2, max = 6), windowStats(points, 10.0..30.0))
  }

  @Test
  fun `rounds the values to whole numbers like the other header stats`() {
    // avg 1 point 666 rounds up, min 0 point 4 down, max 2 point 6 up
    val points = points(1.0 to 0.4, 2.0 to 2.0, 3.0 to 2.6)

    assertEquals(WindowStats(avg = 2, min = 0, max = 3), windowStats(points, 0.0..10.0))
  }

  @Test
  fun `is null when no reading is on screen`() {
    val points = points(0.0 to 1.0, 100.0 to 2.0)

    assertNull(windowStats(points, 10.0..90.0))
  }
}
