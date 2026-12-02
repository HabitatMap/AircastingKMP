package pl.llp.aircasting.ui.chart

import kotlin.math.roundToInt

/** Avg, min and max of the readings on screen, rounded like the header's other values. */
data class WindowStats(val avg: Int, val min: Int, val max: Int)

/**
 * Stats of the [points] (sorted by x) whose x lies in [visible], edges included. Unlike [pointsIn],
 * no neighbours outside it: those only run the line to the edge, they aren't on screen.
 * Null when no reading is visible.
 */
internal fun windowStats(points: List<ChartPoint>, visible: ClosedFloatingPointRange<Double>): WindowStats? {
  var count = 0
  var sum = 0.0
  var min = Double.POSITIVE_INFINITY
  var max = Double.NEGATIVE_INFINITY
  var i = points.lowerBound(visible.start)
  while (i < points.size && points[i].x <= visible.endInclusive) {
    val y = points[i].y
    count++
    sum += y
    if (y < min) min = y
    if (y > max) max = y
    i++
  }
  if (count == 0) return null
  return WindowStats(avg = (sum / count).roundToInt(), min = min.roundToInt(), max = max.roundToInt())
}
