package pl.llp.aircasting.explore

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.MapViewport
import pl.llp.aircasting.domain.MeasurementType
import pl.llp.aircasting.map.MapCamera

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
  /** A station pill was tapped. */
  onStationClick: (uuid: String) -> Unit,
  modifier: Modifier = Modifier,
  /** The zoom [startCentre] opens at. */
  startZoom: Float = USER_ZOOM,
  /** The zoom a [flyTo] lands at; null keeps whatever zoom the user is at. */
  flyToZoom: Float? = USER_ZOOM,
  /** A cluster dot was tapped. The map also centres on it (the SDK's default), to make room for a callout. */
  onClusterClick: (ExploreMarker.Dot) -> Unit = {},
  /** The map was tapped off any marker. */
  onMapClick: () -> Unit = {},
  /**
   * Compose content over the map, given the live camera to pin itself to a map point (as
   * PlatformMap's overlay). Rotation and tilt are off, so ScreenTransform's centre + zoom suffice.
   */
  overlay: @Composable (camera: () -> MapCamera) -> Unit = {},
)