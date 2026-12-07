package pl.llp.aircasting.record

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.ui.components.LoadingSpinner
import pl.llp.aircasting.ui.wizard.WizardScaffold

/**
 * Fixed only, after Start: the AirBeam is being configured and the app waits for its first upload
 * (Mini V2: up to 30 s). Laid out like [ConnectScreen]'s Connecting state.
 */
@Composable
fun ConfiguringScreen(onBack: () -> Unit, onCancel: () -> Unit) {
  val strings = LocalStrings.current
  WizardScaffold(
    progress = NewSessionStep.Confirm.progress,
    onBack = onBack,
    onCancel = onCancel,
    footer = {},
  ) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 116.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) { LoadingSpinner() }
      Spacer(Modifier.height(24.dp))
      Text(
        strings.configuringAirBeamTitle,
        style = MaterialTheme.typography.headlineLargeEmphasized,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(8.dp))
      Text(
        strings.configuringAirBeamBody,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
    }
  }
}
