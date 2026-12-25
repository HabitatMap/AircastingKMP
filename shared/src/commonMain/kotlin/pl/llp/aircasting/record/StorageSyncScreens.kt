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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.bluetooth.storage.DownloadFailure
import pl.llp.aircasting.bluetooth.storage.StorageStep
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.recording.storage.SyncFailure
import pl.llp.aircasting.recording.storage.SyncOutcome
import pl.llp.aircasting.recording.storage.SyncState
import pl.llp.aircasting.ui.components.LoadingSpinner
import pl.llp.aircasting.ui.wizard.WizardButton
import pl.llp.aircasting.ui.wizard.WizardScaffold
import kotlin.time.Duration

/** A session records over the link: nothing to do here but leave. */
@Composable
fun SyncBusyScreen(onExit: () -> Unit) {
  val strings = LocalStrings.current
  SyncMessage(
    progress = SyncStep.Busy.progress,
    title = strings.storageSyncBusyTitle,
    body = strings.storageSyncBusyBody,
    onBack = onExit,
    onCancel = onExit,
    footer = { WizardButton(strings.done, onExit, showChevron = false) },
  )
}

/** Mini V2, estimate over 30 s: legacy's `V2SyncConfirmationRequestedEvent`. */
@Composable
fun SyncConfirmScreen(estimate: Duration, onBack: () -> Unit, onCancel: () -> Unit, onStart: () -> Unit) {
  val strings = LocalStrings.current
  SyncMessage(
    progress = SyncStep.Confirm.progress,
    title = strings.storageSyncConfirmTitle,
    body = strings.storageSyncConfirmBody(estimate.wholeMinutesUp()),
    onBack = onBack,
    onCancel = onCancel,
    footer = { WizardButton(strings.storageSyncStart, onStart) },
  )
}

/**
 * The sync itself, then its outcome. Back and cancel both leave, which cancels a running sync;
 * the syncer still disconnects and clears nothing.
 */
@Composable
fun SyncProgressScreen(state: SyncState, onExit: () -> Unit) {
  val strings = LocalStrings.current
  val finished = state is SyncState.Done || state is SyncState.Failed
  SyncMessage(
    progress = SyncStep.Syncing.progress,
    title = when (state) {
      is SyncState.Done -> strings.storageSyncDoneTitle
      is SyncState.Failed -> strings.storageSyncFailedTitle
      else -> strings.storageSyncingTitle
    },
    body = when (state) {
      is SyncState.Done -> listOfNotNull(strings.outcome(state.outcome), strings.storageSyncUnplug.takeIf { state.unplug })
        .joinToString("\n\n")
      is SyncState.Failed -> strings.failure(state.reason)
      SyncState.Uploading -> strings.storageSyncUploadingBody
      else -> strings.storageSyncingBody
    },
    detail = when (state) {
      is SyncState.DownloadingV1 -> state.step?.let { "${strings.label(it)}: ${strings.storageSyncLines(state.lines, state.reportedLines)}" }
      is SyncState.DownloadingV2 -> strings.storageSyncPercent(state.percent, state.remaining.wholeMinutesUp())
      else -> null
    },
    fraction = (state as? SyncState.DownloadingV2)?.percent?.let { it / 100f },
    busy = !finished,
    onBack = onExit,
    onCancel = onExit,
    footer = { if (finished) WizardButton(strings.done, onExit, showChevron = false) },
  )
}

@Composable
private fun SyncMessage(
  progress: Float,
  title: String,
  body: String,
  onBack: () -> Unit,
  onCancel: () -> Unit,
  footer: @Composable () -> Unit,
  detail: String? = null,
  fraction: Float? = null,
  busy: Boolean = false,
) {
  WizardScaffold(progress = progress, onBack = onBack, onCancel = onCancel, footer = footer) {
    Column(
      // Same top inset as ConnectScreen, so the wizard doesn't jump between steps.
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 116.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      if (busy) {
        Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) { LoadingSpinner() }
        Spacer(Modifier.height(24.dp))
      }
      Text(
        title,
        style = MaterialTheme.typography.headlineLargeEmphasized,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(8.dp))
      Text(
        body,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      fraction?.let {
        Spacer(Modifier.height(24.dp))
        LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
      }
      detail?.let {
        Spacer(Modifier.height(16.dp))
        Text(
          it,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
      }
    }
  }
}

private fun Strings.outcome(outcome: SyncOutcome) = when (outcome) {
  SyncOutcome.Cleared -> storageSyncCleared
  SyncOutcome.KeptCorrupted -> storageSyncKeptCorrupted
  SyncOutcome.UploadPending -> storageSyncUploadPending
  SyncOutcome.NotCleared -> storageSyncNotCleared
  SyncOutcome.Discarded -> storageSyncDiscarded
}

internal fun Strings.failure(reason: SyncFailure) = when (reason) {
  SyncFailure.SessionRecording -> storageSyncBusyBody
  SyncFailure.NotConnected -> "$storageSyncNotConnected $storageSyncNothingCleared"
  SyncFailure.NotOnPhone -> "$storageSyncNotOnPhone $storageSyncNothingCleared"
  is SyncFailure.Download -> when (reason.reason) {
    DownloadFailure.Timeout -> storageSyncTimeout
    DownloadFailure.LinkLost -> storageSyncLinkLost
    DownloadFailure.Rejected -> storageSyncRejected
    DownloadFailure.Unsupported -> storageSyncUnsupported
  } + " " + storageSyncNothingCleared
}

private fun Strings.label(step: StorageStep) = when (step) {
  StorageStep.Mobile -> storageSyncStepMobile
  StorageStep.FixedWifi -> storageSyncStepFixedWifi
  StorageStep.FixedCellular -> storageSyncStepFixedCellular
}

/** "About N min", never 0: a 20 s sync still reads as 1 min. */
internal fun Duration.wholeMinutesUp(): Int = ((inWholeSeconds + 59) / 60).toInt().coerceAtLeast(1)
