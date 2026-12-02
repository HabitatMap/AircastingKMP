package pl.llp.aircasting.active

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.SensorThreshold
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.map.TrackMap
import pl.llp.aircasting.ui.chart.WindowStats

/**
 * The selected stream's whole-session track, growing with every reading. Interactive inline and
 * full screen; the camera lives in the per-stream ViewModel, so both share it.
 */
@Composable
fun SessionMap(
  session: StationDetails, stream: StationStream, threshold: SensorThreshold?,
  modifier: Modifier = Modifier,
  notes: List<GeoLocation> = emptyList(),
  /** The header's AVG. · MIN. · MAX.: the readings in view, as the map pans and zooms. */
  onVisibleStats: ((WindowStats?) -> Unit)? = null,
) {
  val vm = koinViewModel<SessionMapViewModel>(key = "session-map-${stream.id}") {
    parametersOf(session.uuid, stream.sensorName)
  }
  val track by vm.track.collectAsStateWithLifecycle()
  val userCamera by vm.userCamera.collectAsStateWithLifecycle()
  val followZoom by vm.followZoom.collectAsStateWithLifecycle()
  track?.let {
    TrackMap(
      it, threshold, stream.unitSymbol, session.timeZone,
      // A finished session (opened from My Data) frames its whole track; no Centre button.
      live = session.endTime == null,
      userCamera, followZoom, onUserMoved = vm::onUserMoved, onRecentre = vm::recentre, modifier = modifier,
      notes = notes,
      onVisibleStats = onVisibleStats,
    )
  }
}
