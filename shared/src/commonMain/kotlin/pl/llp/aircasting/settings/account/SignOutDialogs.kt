package pl.llp.aircasting.settings.account

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.ui.components.ConfirmDialog

@Composable
internal fun SignOutBlockedDialog(onDismiss: () -> Unit) {
  val strings = LocalStrings.current
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    title = { Text(strings.signOutRecordingTitle) },
    text = { Text(strings.signOutRecordingBody) },
    confirmButton = { TextButton(onClick = onDismiss) { Text(strings.ok) } },
  )
}

@Composable
internal fun SignOutDiscardDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
  val strings = LocalStrings.current
  ConfirmDialog(
    title = strings.signOutUnsentTitle,
    body = strings.signOutUnsentBody,
    confirmLabel = strings.signOutAnyway,
    dismissLabel = strings.cancel,
    onConfirm = onConfirm,
    onDismiss = onDismiss,
  )
}
