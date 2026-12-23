package pl.llp.aircasting.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import pl.llp.aircasting.record.RecordingMethod

@Composable
fun ShellScreen(
  selected: AppTab,
  onSelect: (AppTab) -> Unit,
  /** Home's Turn on location button: the only place outside recording that asks for the permission. */
  onRequestLocation: () -> Unit,
  onOpenSettings: () -> Unit,
  /** A method skips the wizard's method step (Active's "Start …" cards); null opens on it. */
  onStartNewSession: (RecordingMethod?) -> Unit,
  onRecoverData: () -> Unit,
  /** Active's "Finish & sync now": the sync wizard, finishing that session once its data is in. */
  onFinishAndSync: (uuid: String) -> Unit,
  onOpenStation: (uuid: String) -> Unit,
  onOpenSession: (uuid: String, sensorName: String?) -> Unit,
  onOpenFixedSession: (uuid: String, sensorName: String?) -> Unit,
  onOpenPastSessions: () -> Unit,
  /** Set notification on an Active fixed card: our own session's alerts screen. */
  onOpenAlerts: (uuid: String) -> Unit,
) {
  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    bottomBar = { AircastingNavBar(selected, onSelect = onSelect) },
  ) { padding ->
    // Consume what we pad, so tabs using statusBarsPadding() etc. don't apply the inset twice.
    Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
      TabContent(
        selected, onRequestLocation, onOpenSettings, onStartNewSession, onOpenStation, onOpenSession,
        onOpenPastSessions, onOpenFixedSession, onOpenAlerts, onRecoverData, onFinishAndSync,
      )
    }
  }
}
