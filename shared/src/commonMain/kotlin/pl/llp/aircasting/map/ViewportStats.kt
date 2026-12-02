package pl.llp.aircasting.map

import pl.llp.aircasting.domain.TrackPoint
import pl.llp.aircasting.ui.chart.WindowStats
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Avg, min and max of the [points] whose dot lies in the map's view: [camera] over a
 * [widthDp] × [heightDp] map, edges included. [dots] are the [points] projected, same order.
 * Readings without a value don't count. Null when none is in view.
 * A view across the antimeridian (±180°) isn't handled: no track of ours crosses it.
 */
internal fun viewportStats(
  dots: TrackDots, points: List<TrackPoint>, camera: MapCamera, widthDp: Float, heightDp: Float,
): WindowStats? {
  // At density 1 a "pixel" is a dp, as in TrackMap's tap test.
  val worldPerDp = worldUnitsPerPixel(camera.zoom, densityScale = 1f)
  val halfWidth = widthDp / 2 * worldPerDp
  val halfHeight = heightDp / 2 * worldPerDp
  val centreX = WebMercator.x(camera.centerLongitude)
  val centreY = WebMercator.y(camera.centerLatitude)
  var count = 0
  var sum = 0.0
  var min = Double.POSITIVE_INFINITY
  var max = Double.NEGATIVE_INFINITY
  for (i in 0 until dots.size) {
    val value = points[i].value ?: continue
    if (abs(dots.worldX[i] - centreX) > halfWidth || abs(dots.worldY[i] - centreY) > halfHeight) continue
    count++
    sum += value
    if (value < min) min = value
    if (value > max) max = value
  }
  if (count == 0) return null
  return WindowStats(avg = (sum / count).roundToInt(), min = min.roundToInt(), max = max.roundToInt())
}
