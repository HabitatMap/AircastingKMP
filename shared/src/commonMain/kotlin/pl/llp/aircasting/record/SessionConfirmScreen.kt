package pl.llp.aircasting.record

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.ui.theme.LocalBrandColors
import pl.llp.aircasting.ui.wizard.WizardButton
import pl.llp.aircasting.ui.wizard.WizardScaffold

@Composable
fun SessionConfirmScreen(
  state: NewSessionState,
  preparing: PrepareStep?,
  syncPercent: Int,
  failure: String?,
  onBack: () -> Unit,
  onCancel: () -> Unit,
  onStart: () -> Unit,
) {
  val strings = LocalStrings.current
  val summary = strings.summarize(state.form)
  WizardScaffold(
    progress = state.step.progress,
    onBack = onBack,
    onCancel = onCancel,
    footer = {
      if (failure != null) {
        Text(
          failure,
          modifier = Modifier
            .padding(bottom = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.error,
          textAlign = TextAlign.Center,
        )
      }
      val label = when (preparing) {
        null -> strings.startRecording
        PrepareStep.Syncing -> strings.preparingSyncing(syncPercent)
        PrepareStep.Locating -> strings.preparingLocating
        PrepareStep.Configuring -> strings.preparingConfiguring
      }
      WizardButton(label, onStart, enabled = preparing == null, showChevron = false)
    },
  ) {
    Column {
      Text(
        strings.newSessionConfirmTitle,
        style = MaterialTheme.typography.headlineMediumEmphasized,
        color = MaterialTheme.colorScheme.onBackground,
      )
      Spacer(Modifier.height(12.dp))
      Text(
        state.form.method?.let { strings.copyFor(it).confirmBody }.orEmpty(),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(24.dp))
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
      ) {
        Column(
          Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          SummaryRow(strings.summaryTypeLabel) { SummaryValue(summary.type) }
          SummaryDivider()
          SummaryRow(strings.summaryNameLabel) { SummaryValue(summary.name) }
          if (summary.tags.isNotEmpty()) {
            SummaryDivider()
            SummaryRow(strings.summaryTagsLabel) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                summary.tags.forEach { SummaryTag(it) }
              }
            }
          }
          SummaryDivider()
          SummaryRow(strings.summaryIntervalLabel) { SummaryValue(summary.interval) }
          summary.placement?.let { placement ->
            SummaryDivider()
            SummaryRow(strings.summaryPlacementLabel) { SummaryValue(placement) }
          }
        }
      }
    }
  }
}

@Composable
private fun SummaryRow(label: String, value: @Composable () -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(
      label,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    value()
  }
}

@Composable
private fun SummaryValue(value: String) {
  Text(
    value,
    style = MaterialTheme.typography.titleMedium,
    color = MaterialTheme.colorScheme.onBackground,
  )
}

@Composable
private fun SummaryDivider() {
  HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SummaryTag(tag: String) {
  Text(
    tag,
    modifier = Modifier
      .background(
        LocalBrandColors.current.chipContainer,
        RoundedCornerShape(percent = 50),
      )
      .border(1.2.dp, LocalBrandColors.current.accent, RoundedCornerShape(percent = 50))
      .padding(horizontal = 12.dp, vertical = 8.dp),
    style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.onPrimaryContainer,
  )
}