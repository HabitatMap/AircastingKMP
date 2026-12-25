package pl.llp.aircasting.active

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.record.failure
import pl.llp.aircasting.record.wholeMinutesUp
import pl.llp.aircasting.recording.storage.SyncState

/**
 * "Finish recording" while the AirBeam hands over what it still holds. Back and a tap outside do nothing,
 * as in legacy's `SyncAndFinishV2SessionDialog`: the only way out of a running sync is to discard.
 */
@Composable
internal fun FinishSyncDialog(sync: SyncState, onDiscard: () -> Unit, onClose: () -> Unit) {
  val strings = LocalStrings.current
  AlertDialog(
    onDismissRequest = {},
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    title = { Text(strings.title(sync)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(strings.body(sync))
        if (sync is SyncState.DownloadingV2) {
          LinearProgressIndicator(progress = { sync.percent / 100f }, modifier = Modifier.fillMaxWidth())
          Text(strings.storageSyncPercent(sync.percent, sync.remaining.wholeMinutesUp()))
        }
      }
    },
    confirmButton = {
      if (sync is SyncState.Ended) {
        TextButton(onClick = onClose) { Text(strings.done) }
      } else {
        TextButton(
          onClick = onDiscard,
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text(strings.activeDiscardAndFinish) }
      }
    },
  )
}

private fun Strings.title(sync: SyncState) = when (sync) {
  is SyncState.Done -> storageSyncDoneTitle
  is SyncState.Failed -> storageSyncFailedTitle
  else -> activeFinishSyncTitle
}

private fun Strings.body(sync: SyncState) = when (sync) {
  is SyncState.Done -> activeFinishSyncDone
  is SyncState.Failed -> "${failure(sync.reason)}\n\n$activeFinishSyncRetry"
  else -> activeFinishSyncBody
}
