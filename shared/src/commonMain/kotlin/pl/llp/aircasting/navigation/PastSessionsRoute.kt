package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import pl.llp.aircasting.export.SessionExportHost
import pl.llp.aircasting.export.SessionExportViewModel
import pl.llp.aircasting.mydata.PastSessionsScreen
import pl.llp.aircasting.mydata.PastSessionsViewModel
import pl.llp.aircasting.mydata.menuActions

/** My Data → Past Sessions → "View all". */
@Serializable
data object PastSessionsRoute

@Composable
fun PastSessionsDestination(
  onBack: () -> Unit,
  onOpenSession: (uuid: String, sensorName: String?) -> Unit,
  onOpenFixedSession: (uuid: String, sensorName: String?) -> Unit,
) {
  val vm = koinViewModel<PastSessionsViewModel>()
  val export = koinViewModel<SessionExportViewModel>()
  val state by vm.state.collectAsStateWithLifecycle()
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onShown() }
  PastSessionsScreen(
    state, onBack = onBack, onSelectStream = vm::selectStream,
    onSeeDetails = onOpenSession, onSeeFixedDetails = onOpenFixedSession,
    onOpenActions = vm::openActions, menuActions = vm.menuActions(export::open), onRefresh = vm::refresh,
  )
  SessionExportHost(export)
}
