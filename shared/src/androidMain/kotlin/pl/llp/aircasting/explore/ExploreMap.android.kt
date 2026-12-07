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
import pl.llp.aircasting.domain.MeasurementType
import pl.llp.aircasting.ui.components.StationPill
import pl.llp.aircasting.ui.theme.LocalAqColors
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapsComposeExperimentalApi
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberComposeBitmapDescriptor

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
  val dotColour = MaterialTheme.colorScheme.primaryContainer

  GoogleMap(
    modifier = modifier,
    cameraPositionState = camera,
    properties = properties,
    uiSettings = MapUiSettings(zoomControlsEnabled = false, mapToolbarEnabled = false),
  ) {
    val dotIcon = rememberComposeBitmapDescriptor(dotColour) { ClusterDot() }

    markers.forEach { marker ->
      when (marker) {
        is ExploreMarker.Dot -> key(marker) {
          Marker(
            state = rememberUpdatedMarkerState(marker.location.toLatLng()),
            icon = dotIcon,
            anchor = CENTER,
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
}

@Composable
private fun ClusterDot() {
  val colour = MaterialTheme.colorScheme.primaryContainer
  // Larger than a station's ~45 dp halo (StationPill), so clusters stand out from single stations.
  Box(Modifier.size(48.dp).background(colour.copy(alpha = 0.4f), CircleShape), contentAlignment = Alignment.Center) {
    Box(Modifier.size(24.dp).background(colour, CircleShape))
  }
}

private fun GeoLocation.toLatLng() = LatLng(latitude, longitude)

private val CENTER = androidx.compose.ui.geometry.Offset(0.5f, 0.5f)
private val START = GeoLocation(39.8, -98.6) // contiguous US
private const val START_ZOOM = 3f
