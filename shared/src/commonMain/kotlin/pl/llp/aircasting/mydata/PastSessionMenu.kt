package pl.llp.aircasting.mydata

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_delete
import aircasting.shared.generated.resources.ic_edit
import aircasting.shared.generated.resources.ic_favorite
import aircasting.shared.generated.resources.ic_ios_share
import aircasting.shared.generated.resources.ic_tag
import aircasting.shared.generated.resources.ic_share
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.record.SessionField
import pl.llp.aircasting.record.TagsField
import pl.llp.aircasting.ui.components.ActionGroup
import pl.llp.aircasting.ui.components.ActionRow
import pl.llp.aircasting.ui.components.OutlinedActionButton
import pl.llp.aircasting.settings.SettingsSheet
import pl.llp.aircasting.ui.rememberShareText

/** What the card's ⋯ menu can do; the screens pass the ViewModel's functions. */
class PastSessionMenuActions(
  val onRequestDelete: () -> Unit,
  val onConfirmDelete: () -> Unit,
  val onClose: () -> Unit,
  val onEdit: () -> Unit,
  val onRename: () -> Unit,
  val onEditTags: () -> Unit,
  val onName: (String) -> Unit,
  val onTagDraft: (String) -> Unit,
  val onRemoveTag: (String) -> Unit,
  val onSave: () -> Unit,
  /** Export to CSV ›: the Actions sheet gives way to the CSV Export sheet, which the route hosts. */
  val onExport: (uuid: String) -> Unit,
)

/** [export] opens the CSV Export sheet on a session: its own ViewModel, shared with Active. */
@Composable
fun PastSessionsViewModel.menuActions(export: (uuid: String) -> Unit) = remember(this, export) {
  PastSessionMenuActions(
    ::requestDelete, ::confirmDelete, ::closeMenu, ::openEdit, ::openRename, ::openEditTags,
    ::editName, ::editTagDraft, ::removeTag, ::save,
    onExport = { uuid ->
      closeMenu()
      export(uuid)
    },
  )
}

/** The open step of the ⋯ menu, if any. Shared by the My Data tab and the Past sessions list. */
@Composable
fun PastSessionMenuHost(menu: PastSessionMenu?, actions: PastSessionMenuActions) {
  when (menu?.step) {
    null -> Unit
    MenuStep.Actions -> ActionsSheet(menu.card, actions)
    MenuStep.Edit -> EditSheet(actions)
    MenuStep.Rename -> menu.form?.let { RenameSheet(it, actions) }
    MenuStep.EditTags -> menu.form?.let { EditTagsSheet(it, actions) }
    MenuStep.ConfirmDelete -> DeleteDialog(menu.card.name, actions)
  }
}

/** Figma 1014:31165. Done and Cancel both just close: every row acts on its own. */
@Composable
private fun ActionsSheet(card: PastSessionCard, actions: PastSessionMenuActions) {
  val strings = LocalStrings.current
  val colors = MaterialTheme.colorScheme
  val share = rememberShareText()
  SettingsSheet(strings.pastSessionActions, onDismiss = actions.onClose, onConfirm = actions.onClose) {
    ActionGroup {
      ActionRow(Res.drawable.ic_edit, strings.pastSessionEdit, colors.onSurface, actions.onEdit, chevron = true)
      // Stub: favourites aren't built. Shown and inert, like Active's "Finish & sync now".
      ActionRow(Res.drawable.ic_favorite, strings.sessionAddToFavorites, colors.onSurface, onClick = {})
      // Legacy shows "upload pending" after the tap; a disabled row with the reason says it up front.
      ActionRow(
        Res.drawable.ic_share, strings.pastSessionShare, colors.onSurface,
        onClick = card.shareLink?.let { link ->
          {
            share(strings.pastSessionShareText(link), strings.pastSessionShareSubject)
            actions.onClose()
          }
        },
        supporting = strings.pastSessionShareUnavailable.takeIf { card.shareLink == null },
      )
      ActionRow(Res.drawable.ic_ios_share, strings.sessionExportCsv, colors.onSurface, onClick = { actions.onExport(card.uuid) }, chevron = true)
      ActionRow(Res.drawable.ic_delete, strings.pastSessionDelete, colors.error, actions.onRequestDelete)
    }
  }
}

/**
 * "Edit ›" in the Actions sheet. Figma draws the Rename and Edit tags sheets but not how Edit reaches them;
 * this sheet picks one, styled like Actions.
 */
@Composable
private fun EditSheet(actions: PastSessionMenuActions) {
  val strings = LocalStrings.current
  val color = MaterialTheme.colorScheme.onSurface
  SettingsSheet(strings.pastSessionEdit, onDismiss = actions.onClose, onConfirm = actions.onClose) {
    ActionGroup {
      ActionRow(Res.drawable.ic_edit, strings.pastSessionRename, color, actions.onRename, chevron = true)
      ActionRow(Res.drawable.ic_tag, strings.pastSessionEditTags, color, actions.onEditTags, chevron = true)
    }
  }
}

/** Figma 958:14626. Done and Save both save. */
@Composable
private fun RenameSheet(form: EditForm, actions: PastSessionMenuActions) {
  val strings = LocalStrings.current
  EditFormSheet(strings.pastSessionRename, form, actions) {
    SessionField(
      value = form.name,
      onValueChange = actions.onName,
      label = strings.sessionNameLabel,
      placeholder = strings.sessionNamePlaceholder,
      imeAction = ImeAction.Done,
      hint = form.error?.let(strings::describe),
      isError = form.error != null,
    )
  }
}

/** Figma 958:14911, without the latest / matching tag suggestions (parked). */
@Composable
private fun EditTagsSheet(form: EditForm, actions: PastSessionMenuActions) {
  val strings = LocalStrings.current
  EditFormSheet(strings.pastSessionEditTags, form, actions) {
    TagsField(
      chips = form.tags,
      draft = form.tagDraft,
      onDraft = actions.onTagDraft,
      onCommit = actions.onSave,
      onRemove = actions.onRemoveTag,
    )
    form.error?.let {
      Text(strings.describe(it), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
  }
}

@Composable
private fun EditFormSheet(title: String, form: EditForm, actions: PastSessionMenuActions, field: @Composable () -> Unit) {
  SettingsSheet(title, onDismiss = actions.onClose, onConfirm = actions.onSave, confirmEnabled = !form.saving) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { field() }
      OutlinedActionButton(LocalStrings.current.save, onClick = actions.onSave, Modifier.fillMaxWidth())
    }
  }
}

private fun Strings.describe(error: EditError) = when (error) {
  EditError.EmptyName -> pastSessionNameEmpty
  EditError.Failed -> pastSessionEditFailed
}

/** Figma 958:14440. */
@Composable
private fun DeleteDialog(sessionName: String, actions: PastSessionMenuActions) {
  val strings = LocalStrings.current
  AlertDialog(
    onDismissRequest = actions.onClose,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    title = { Text(strings.pastSessionDeleteTitle(sessionName)) },
    text = { Text(strings.pastSessionDeleteBody) },
    confirmButton = {
      TextButton(
        onClick = actions.onConfirmDelete,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
      ) { Text(strings.pastSessionDeleteConfirm) }
    },
    dismissButton = { TextButton(onClick = actions.onClose) { Text(strings.pastSessionDeleteKeep) } },
  )
}
