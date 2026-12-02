package pl.llp.aircasting.map

import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.TrackPoint
import pl.llp.aircasting.ui.chart.WindowStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ViewportStatsTest {
  // Zoom 0: the whole world is 256 dp wide. A 128 dp square map centred on 0 0 shows
  // longitudes -90 to 90 and latitudes about -66 to 66.
  private val camera = MapCamera(centerLatitude = 0.0, centerLongitude = 0.0, zoom = 0f)

  private fun at(latitude: Double, longitude: Double, value: Double?) =
    TrackPoint(GeoLocation(latitude, longitude), value)

  private fun stats(camera: MapCamera, vararg points: TrackPoint): WindowStats? {
    val track = points.toList()
    return viewportStats(TrackDots.of(track, threshold = null), track, camera, widthDp = 128f, heightDp = 128f)
  }

  @Test
  fun `counts only the readings inside the view`() {
    val stats = stats(
      camera,
      at(0.0, 0.0, 4.0),
      at(10.0, 45.0, 8.0),
      at(0.0, 100.0, 100.0), // east of the view
      at(70.0, 0.0, 0.0), // north of the view
    )

    assertEquals(WindowStats(avg = 6, min = 4, max = 8), stats)
  }

  @Test
  fun `includes readings exactly on the edge of the view`() {
    val stats = stats(camera, at(0.0, -90.0, 2.0), at(0.0, 90.0, 6.0))

    assertEquals(WindowStats(avg = 4, min = 2, max = 6), stats)
  }

  @Test
  fun `skips readings without a value`() {
    val stats = stats(camera, at(0.0, 0.0, null), at(0.0, 10.0, 3.0))

    assertEquals(WindowStats(avg = 3, min = 3, max = 3), stats)
  }

  @Test
  fun `pans with the camera`() {
    val stats = stats(camera.copy(centerLongitude = 100.0), at(0.0, 0.0, 1.0), at(0.0, 100.0, 9.0))

    assertEquals(WindowStats(avg = 9, min = 9, max = 9), stats)
  }

  @Test
  fun `zooming in narrows the view`() {
    // Zoom 1 doubles the world: the same 128 dp now spans longitudes -45 to 45.
    val stats = stats(camera.copy(zoom = 1f), at(0.0, 0.0, 2.0), at(0.0, 60.0, 50.0))

    assertEquals(WindowStats(avg = 2, min = 2, max = 2), stats)
  }

  @Test
  fun `is null when no reading is in view`() {
    assertNull(stats(camera, at(0.0, 120.0, 5.0)))
  }
}
