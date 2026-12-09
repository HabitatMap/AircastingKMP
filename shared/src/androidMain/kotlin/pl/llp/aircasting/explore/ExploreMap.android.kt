package pl.llp.aircasting.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.flow.filterNotNull
import pl.llp.aircasting.domain.ExploreSource
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.GeoSquare
import pl.llp.aircasting.domain.MapViewport
import pl.llp.aircasting.domain.MeasurementLevel
import pl.llp.aircasting.domain.MeasurementType
import pl.llp.aircasting.map.MapCamera
import pl.llp.aircasting.ui.components.ClusterMarker
import pl.llp.aircasting.ui.components.StationPill
import pl.llp.aircasting.ui.theme.LocalAqColors
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapsComposeExperimentalApi
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberComposeBitmapDescriptor
import pl.llp.aircasting.ui.theme.LocalBrandColors

@OptIn(MapsComposeExperimentalApi::class)
@Composable
actual fun ExploreMap(
  markers: List<ExploreMarker>,
  colourType: MeasurementType?,
  initialCamera: MapViewport?,
  startCentre: GeoLocation?,
  flyTo: GeoLocation?,
  onFlownTo: () -> Unit,
  onCameraIdle: (MapViewport) -> Unit,
  onStationClick: (uuid: String) -> Unit,
  modifier: Modifier,
  startZoom: Float,
  flyToZoom: Float?,
  onClusterClick: (ExploreMarker.Dot) -> Unit,
  onMapClick: () -> Unit,
  overlay: @Composable (camera: () -> MapCamera) -> Unit,
) {
  // Pinned at first composition: later idles update state.camera, but must not move this map.
  val restored = remember { initialCamera }
  val camera = rememberCameraPositionState {
    position = restored?.let { CameraPosition.fromLatLngZoom(it.centre.toLatLng(), it.zoom.toFloat()) }
      ?: CameraPosition.fromLatLngZoom(START.toLatLng(), START_ZOOM)
  }
  val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
  LaunchedEffect(camera) {
    // Re-runs when the camera stops moving, and once when the map attaches (projection turns non-null).
    snapshotFlow {
      if (camera.isMoving) null
      else camera.projection?.visibleRegion?.latLngBounds?.let { bounds ->
        MapViewport(
          GeoSquare(
            north = bounds.northeast.latitude,
            south = bounds.southwest.latitude,
            east = bounds.northeast.longitude,
            west = bounds.southwest.longitude,
          ),
          zoom = camera.position.zoom.toDouble(),
          centre = camera.position.target.let { GeoLocation(it.latitude, it.longitude) },
        )
      }
    }
      .filterNotNull()
      .collect { currentOnCameraIdle(it) }
  }
  LaunchedEffect(startCentre) {
    if (restored != null) return@LaunchedEffect // re-created map: stay where the user left it
    startCentre?.let { camera.move(CameraUpdateFactory.newLatLngZoom(it.toLatLng(), startZoom)) }
  }
  val currentOnFlownTo by rememberUpdatedState(onFlownTo)
  LaunchedEffect(flyTo) {
    flyTo?.let {
      // newLatLng only re-centres: the zoom stays where the user left it.
      val update = flyToZoom?.let { zoom -> CameraUpdateFactory.newLatLngZoom(it.toLatLng(), zoom) }
        ?: CameraUpdateFactory.newLatLng(it.toLatLng())
      camera.move(update)
      currentOnFlownTo()
    }
  }
  val style = mapStyle()
  val satellite = satelliteMap()
  val properties = remember(style, satellite) {
    if (satellite) MapProperties(mapType = MapType.HYBRID) else MapProperties(mapStyleOptions = MapStyleOptions(style))
  }
  val uncoloured = LocalBrandColors.current.accent
  val aqColors = LocalAqColors.current

  Box(modifier) {
    GoogleMap(
      modifier = Modifier.matchParentSize(),
      cameraPositionState = camera,
      properties = properties,
      // No rotation or tilt: the overlay places itself from centre + zoom only (ScreenTransform).
      uiSettings = MapUiSettings(
        zoomControlsEnabled = false,
        mapToolbarEnabled = false,
        rotationGesturesEnabled = false,
        tiltGesturesEnabled = false,
      ),
      onMapClick = { onMapClick() },
    ) {
      // One bitmap per level (null = uncoloured), shared by every cluster: a cluster's look depends only on its level.
      // A fixed list, so the remember calls stay in the same order every composition.
      val dotIcons = (MeasurementLevel.entries + null).associateWith { level ->
        val colour = level?.let(aqColors::forLevel) ?: uncoloured
        rememberComposeBitmapDescriptor(colour) { ClusterMarker(colour) }
      }

      markers.forEach { marker ->
        when (marker) {
          is ExploreMarker.Dot -> key(marker) {
            Marker(
              state = rememberUpdatedMarkerState(marker.location.toLatLng()),
              icon = dotIcons.getValue(marker.level),
              anchor = CENTER,
              // Returning false keeps the SDK's default: it animates the camera to centre the cluster,
              // so the callout pinned on it (and running right) has room on screen.
              onClick = { onClusterClick(marker); false },
            )
          }

          is ExploreMarker.Station -> key(marker.station.uuid) {
            val label = marker.label(colourType)
            MarkerComposable(
              label, marker,
              state = rememberUpdatedMarkerState(marker.station.location.toLatLng()),
              anchor = CENTER,
              // Returning true consumes the tap.
              // Otherwise, Google Maps also centres the camera on the marker while the screen slides in.
              onClick = { onStationClick(marker.station.uuid); true },
            ) {
              StationPill(
                label,
                marker.level?.let(LocalAqColors.current::forLevel),
                airBeam = marker.station.source == ExploreSource.AirBeam,
              )
            }
          }
        }
      }
    }
    // `position` is snapshot state that maps-compose updates on every camera frame.
    overlay { camera.position.let { MapCamera(it.target.latitude, it.target.longitude, it.zoom) } }
  }
}


private fun GeoLocation.toLatLng() = LatLng(latitude, longitude)

private val CENTER = androidx.compose.ui.geometry.Offset(0.5f, 0.5f)
private val START = GeoLocation(39.8, -98.6) // contiguous US
private const val START_ZOOM = 3f
