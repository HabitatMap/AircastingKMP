package pl.llp.aircasting.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.record.SessionField
import pl.llp.aircasting.settings.SettingsSheet
import pl.llp.aircasting.ui.components.OutlinedActionButton

/** The CSV Export sheet while [vm] has one open. Each route that shows a card's ⋯ menu hosts one. */
@Composable
fun SessionExportHost(vm: SessionExportViewModel) {
  val form by vm.form.collectAsStateWithLifecycle()
  form?.let { SessionExportSheet(it, onEmail = vm::editEmail, onSend = vm::send, onClose = vm::close) }
}

/**
 * Figma 717:4362. Done and Send both send, like the Rename sheet's Done and Save. Once the server took it,
 * the form gives way to legacy's "emailed within minutes" message and Done closes.
 */
@Composable
fun SessionExportSheet(form: ExportForm, onEmail: (String) -> Unit, onSend: () -> Unit, onClose: () -> Unit) {
  val strings = LocalStrings.current
  SettingsSheet(
    strings.sessionExportTitle,
    onDismiss = onClose,
    onConfirm = if (form.sent) onClose else onSend,
    confirmEnabled = !form.sending,
  ) {
    Column(
      Modifier.padding(start = 16.dp, end = 16.dp, bottom = 48.dp),
      verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
      if (form.sent) {
        Text(strings.sessionExportSent, style = MaterialTheme.typography.bodyLarge)
        return@Column
      }
      Text(strings.sessionExportBody, style = MaterialTheme.typography.bodyLarge)
      SessionField(
        value = form.email,
        onValueChange = onEmail,
        label = strings.sessionExportEmailLabel,
        placeholder = strings.sessionExportEmailPlaceholder,
        imeAction = ImeAction.Done,
        hint = form.error?.let(strings::describe),
        enabled = !form.sending,
        isError = form.error != null,
        keyboardType = KeyboardType.Email,
      )
      OutlinedActionButton(strings.sessionExportSend, onClick = onSend, Modifier.fillMaxWidth())
    }
  }
}

private fun Strings.describe(error: ExportError) = when (error) {
  ExportError.InvalidEmail -> sessionExportInvalidEmail
  ExportError.NotUploaded -> sessionExportNotUploaded
  ExportError.Failed -> sessionExportFailed
}
