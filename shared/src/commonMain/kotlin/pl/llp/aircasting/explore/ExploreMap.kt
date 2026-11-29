package pl.llp.aircasting.explore

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.MapViewport
import pl.llp.aircasting.domain.MeasurementType

/** Where Explore's "around me" lands: about a city. */
const val USER_ZOOM = 10f

/**
 * The platform map: Google Maps on Android, Google Maps iOS SDK on iOS" (KMP_ARCHITECTURE.md §6 — maps stay
 * native). Draws [markers] and reports the visible area each time the camera comes to rest.
 */
@Composable
expect fun ExploreMap(
  markers: List<ExploreMarker>,
  colourType: MeasurementType?,
  /**
   * Opens the camera here instead of the default start. Read once, when the map enters composition;
   * if set, [startCentre] is ignored so coming back doesn't snap to the user's location.
   */
  initialCamera: MapViewport?,
  /** Moves the camera here when it turns non-null. */
  startCentre: GeoLocation?,
  flyTo: GeoLocation?,
  onFlownTo: () -> Unit,
  onCameraIdle: (MapViewport) -> Unit,
  /** A station pill was tapped. Dots (clusters / zoomed-out) aren't tappable. */
  onStationClick: (uuid: String) -> Unit,
  modifier: Modifier = Modifier,
  /** The zoom [startCentre] opens at. */
  startZoom: Float = USER_ZOOM,
  /** The zoom a [flyTo] lands at; null keeps whatever zoom the user is at. */
  flyToZoom: Float? = USER_ZOOM,
)