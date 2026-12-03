package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import pl.llp.aircasting.alerts.ThresholdAlertsAction
import pl.llp.aircasting.explore.StationDetailsScreen
import pl.llp.aircasting.explore.StationDetailsState
import pl.llp.aircasting.explore.StationDetailsViewModel
import pl.llp.aircasting.explore.StationGraph
import pl.llp.aircasting.map.StationMap

/** Only the uuid: `/explore/stations/{uuid}` returns the rest (docs/API_V3.md → Explore station details). */
@Serializable
data class StationDetailsRoute(val uuid: String)

@Composable
fun StationDetailsDestination(uuid: String, onBack: () -> Unit, onOpenAlerts: () -> Unit) {
  val vm = koinViewModel<StationDetailsViewModel> { parametersOf(uuid) }
  val state by vm.state.collectAsStateWithLifecycle()
  StationDetailsScreen(
    state, onBack = onBack, onRetry = vm::load, onSelectStream = vm::selectStream,
    onThresholdChange = vm::saveThreshold,
    // Explore's stats are the server's 24 h, not the graph's window.
    graph = { details, stream, threshold, _, modifier -> StationGraph(details, stream, threshold, modifier) },
    // Explore's stats are the server's 24 h, not the map's view.
    map = { details, stream, threshold, fullScreen, _, modifier ->
      StationMap(details, stream, threshold, interactive = fullScreen, modifier)
    },
    actions = { ThresholdAlertsAction((state as? StationDetailsState.Content)?.details, onOpenAlerts) },
  )
}