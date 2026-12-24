package pl.llp.aircasting.settings.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings

/**
 * Asks what went wrong, sends it, then thanks: sending is queued on the phone, so it cannot fail here.
 * @param accountEmail offered with an unticked box; null for no box.
 */
@Composable
internal fun ReportProblemDialog(
  accountEmail: String?,
  onSend: (note: String, includeEmail: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val strings = LocalStrings.current
  var note by remember { mutableStateOf("") }
  var includeEmail by remember { mutableStateOf(false) }
  var sent by remember { mutableStateOf(false) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (sent) strings.reportProblemSentTitle else strings.reportProblemTitle) },
    text = {
      if (sent) {
        Text(strings.reportProblemSent)
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
          Text(strings.reportProblemExplainer)
          OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(strings.reportProblemNoteLabel) },
            minLines = 4,
          )
          if (accountEmail != null) {
            // The whole row toggles, and a screen reader reads it as one labelled checkbox.
            Row(
              Modifier
                .fillMaxWidth()
                .toggleable(includeEmail, role = Role.Checkbox) { includeEmail = it }
                .padding(vertical = 12.dp),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(includeEmail, onCheckedChange = null)
              Text(strings.reportProblemIncludeEmail(accountEmail))
            }
          }
        }
      }
    },
    confirmButton = {
      if (sent) {
        TextButton(onClick = onDismiss) { Text(strings.ok) }
      } else {
        TextButton(
          onClick = {
            onSend(note.trim(), includeEmail)
            sent = true
          },
          enabled = note.isNotBlank(),
        ) { Text(strings.reportProblemSend) }
      }
    },
    dismissButton = if (sent) null else {
      { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    },
  )
}
