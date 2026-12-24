package pl.llp.aircasting.settings.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.navigation.SettingsRoute
import pl.llp.aircasting.navigation.title
import pl.llp.aircasting.settings.SettingsLinkRow
import pl.llp.aircasting.settings.SettingsScaffold
import pl.llp.aircasting.settings.SettingsSection
import pl.llp.aircasting.ui.components.LoadingSpinner

@Composable
fun SettingsHelpScreen(
  state: HelpScreenState,
  onBack: () -> Unit,
  onOpen: (url: String) -> Unit,
  onRetry: () -> Unit,
  accountEmail: String?,
  onReportProblem: (note: String, includeEmail: Boolean) -> Unit,
) {
  val strings = LocalStrings.current
  var reporting by remember { mutableStateOf(false) }
  SettingsScaffold(title = strings.title(SettingsRoute.Help), onBack = onBack) { padding ->
    // Same scroll/padding/spacing as SettingsAppScreen.
    Column(
      Modifier
        .fillMaxSize()
        .padding(padding)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp)
        .padding(bottom = 40.dp),
      verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
      // Outside the server-driven links: reporting must work when they fail to load, e.g. offline.
      SettingsSection(header = null) {
        SettingsLinkRow(strings.reportProblemTitle, subtitle = strings.reportProblemSubtitle) { reporting = true }
      }
      when (state) {
        HelpScreenState.Loading -> LoadingSpinner(Modifier.align(Alignment.CenterHorizontally))
        HelpScreenState.Error -> Column(
          Modifier.align(Alignment.CenterHorizontally),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(strings.errorTitle, style = MaterialTheme.typography.bodyLarge)
          TextButton(onClick = onRetry) { Text(strings.errorRetry) }
        }
        is HelpScreenState.Content -> {
          LinkSection(strings.settingsHelpTitle, state.links.help, onOpen)
          LinkSection(strings.helpSectionActions, state.links.actions, onOpen)
        }
      }
    }
  }
  if (reporting) ReportProblemDialog(accountEmail, onSend = onReportProblem, onDismiss = { reporting = false })
}

@Composable
private fun LinkSection(header: String, links: List<HelpLink>, onOpen: (String) -> Unit) {
  // Server-driven: an emptied list shouldn't leave an orphan header.
  if (links.isEmpty()) return
  SettingsSection(header) {
    links.forEach { link -> SettingsLinkRow(link.title) { onOpen(link.url) } }
  }
}
