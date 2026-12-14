package pl.llp.aircasting.settings.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.ui.clearFocusOnTap
import pl.llp.aircasting.ui.components.ConfirmDialog

@Composable
internal fun DeleteAccountConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
  val strings = LocalStrings.current
  ConfirmDialog(
    title = strings.deleteAccountConfirmTitle,
    body = strings.deleteAccountConfirmBody,
    confirmLabel = strings.deleteAccountSendCode,
    dismissLabel = strings.cancel,
    onConfirm = onConfirm,
    onDismiss = onDismiss,
  )
}

@Composable
internal fun DeleteAccountCodeDialog(
  email: String,
  isRejected: Boolean,
  onSubmit: (String) -> Unit,
  onResend: () -> Unit,
  onDismiss: () -> Unit,
) {
  val strings = LocalStrings.current
  var code by remember { mutableStateOf("") }
  val focus = LocalFocusManager.current
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(strings.deleteAccountCodeTitle) },
    text = {
      Column(Modifier.clearFocusOnTap(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(strings.deleteAccountCodeBody(email))
        OutlinedTextField(
          value = code,
          // Filter at the source: the backend code is exactly 4 digits, so anything else is a
          // guaranteed 401 and a wasted round trip.
          onValueChange = { input -> if (input.length <= CodeLength && input.all(Char::isDigit)) code = input },
          modifier = Modifier.fillMaxWidth(),
          label = { Text(strings.deleteAccountCodeLabel) },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
          keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
          isError = isRejected,
          supportingText = if (isRejected) {
            { Text(strings.deleteAccountCodeInvalid, color = MaterialTheme.colorScheme.error) }
          } else null,
          singleLine = true,
        )
        TextButton(onClick = { code = ""; onResend() }) { Text(strings.deleteAccountResend) }
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onSubmit(code) },
        enabled = code.length == CodeLength,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
      ) { Text(strings.accountDeleteAccount) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } },
  )
}

private const val CodeLength = 4