package pl.llp.aircasting.record

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.ui.components.ConfirmDialog

/** Legacy `SyncBeforeNewV2SessionDialog`: the Mini V2 still holds measurements of an earlier session. */
@Composable
fun SavedSessionDialog(canSync: Boolean, onSync: () -> Unit, onDiscard: () -> Unit, onDismiss: () -> Unit) {
  val strings = LocalStrings.current
  if (!canSync) {
    ConfirmDialog(
      title = strings.savedSessionTitle,
      body = strings.savedSessionNotOnPhoneBody,
      confirmLabel = strings.savedSessionDiscard,
      dismissLabel = strings.cancel,
      onConfirm = onDiscard,
      onDismiss = onDismiss,
    )
    return
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    title = { Text(strings.savedSessionTitle) },
    text = { Text(strings.savedSessionBody) },
    confirmButton = { TextButton(onClick = onSync) { Text(strings.savedSessionSync) } },
    dismissButton = {
      TextButton(
        onClick = onDiscard,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
      ) { Text(strings.savedSessionDiscard) }
    },
  )
}
