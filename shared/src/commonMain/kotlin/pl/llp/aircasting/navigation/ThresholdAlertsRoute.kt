package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import pl.llp.aircasting.alerts.ThresholdAlertsScreen
import pl.llp.aircasting.alerts.ThresholdAlertsViewModel
import pl.llp.aircasting.alerts.alertStreams
import pl.llp.aircasting.di.FixedSessionDetailsQualifier
import pl.llp.aircasting.domain.ThresholdsRepository
import pl.llp.aircasting.explore.StationDetailsState
import pl.llp.aircasting.explore.StationDetailsViewModel

/**
 * "Set notification thresholds" for station [uuid]. [own]: one of our fixed sessions (the DB, synced) rather
 * than an Explore station (the network) — the same two sources the details screens read.
 */
@Serializable
data class ThresholdAlertsRoute(val uuid: String, val own: Boolean)

@Composable
fun ThresholdAlertsDestination(route: ThresholdAlertsRoute, onBack: () -> Unit) {
  // The station card and NOW values, live like on details. A fresh ViewModel for this entry: the details
  // screen's is scoped to its own back-stack entry.
  val station = if (route.own) {
    koinViewModel<StationDetailsViewModel>(qualifier = FixedSessionDetailsQualifier) { parametersOf(route.uuid, null) }
  } else {
    koinViewModel<StationDetailsViewModel> { parametersOf(route.uuid) }
  }
  val state by station.state.collectAsStateWithLifecycle()
  val details = (state as? StationDetailsState.Content)?.details
  val repository = koinInject<ThresholdsRepository>()
  val thresholds by remember(repository) { repository.observe() }.collectAsStateWithLifecycle(null)

  val alerts = koinViewModel<ThresholdAlertsViewModel>()
  val form by alerts.form.collectAsStateWithLifecycle()
  // The streams come with the details, so the form opens once they're in.
  var opened by remember { mutableStateOf(false) }
  LaunchedEffect(details != null) {
    if (details != null) {
      alerts.open(route.uuid, details.source, details.alertStreams)
      opened = true
    }
  }
  // The ViewModel closes the form only after a save went through: leave the screen then.
  LaunchedEffect(opened, form == null) { if (opened && form == null) onBack() }

  ThresholdAlertsScreen(
    details, thresholds, form,
    onBack = onBack,
    onToggle = alerts::toggle,
    onThreshold = alerts::editThreshold,
    onFrequency = alerts::setFrequency,
    onSave = alerts::save,
    onRetry = alerts::retry,
  )
}
