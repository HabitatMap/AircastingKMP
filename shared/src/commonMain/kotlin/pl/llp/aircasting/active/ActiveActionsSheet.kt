package pl.llp.aircasting.active

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_add_notes
import aircasting.shared.generated.resources.ic_favorite
import aircasting.shared.generated.resources.ic_ios_share
import aircasting.shared.generated.resources.ic_notification_add
import aircasting.shared.generated.resources.ic_share
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.settings.SettingsSheet
import pl.llp.aircasting.ui.components.ActionGroup
import pl.llp.aircasting.ui.components.ActionRow
import pl.llp.aircasting.ui.rememberShareText

/**
 * The Active card's ⋯ sheet. Figma draws the ⋯ (461:2780) but no sheet for it: this one is styled
 * like My Data's (1014:31165). Done and Cancel both just close. Favorites is an inert stub until
 * that feature exists.
 */
@Composable
fun ActiveActionsSheet(
  card: ActiveSessionCard,
  onClose: () -> Unit,
  onAddNote: () -> Unit,
  onExport: () -> Unit,
  onSetNotification: () -> Unit,
) {
  val strings = LocalStrings.current
  val color = MaterialTheme.colorScheme.onSurface
  val share = rememberShareText()
  SettingsSheet(strings.pastSessionActions, onDismiss = onClose, onConfirm = onClose) {
    ActionGroup {
      ActionRow(Res.drawable.ic_favorite, strings.sessionAddToFavorites, color, onClick = {})
      if (card.isFixed) {
        // Legacy's threshold alert (CreateThresholdAlertBottomSheet), fixed sessions only as there: the server
        // emails from uploaded measurements, and a recording mobile session may not be on the server yet.
        ActionRow(Res.drawable.ic_notification_add, strings.sessionSetNotification, color, onSetNotification, chevron = true)
        // Same row as My Data's: disabled with the reason when the server sent no link.
        ActionRow(
          Res.drawable.ic_share, strings.pastSessionShare, color,
          onClick = card.shareLink?.let { link ->
            {
              share(strings.pastSessionShareText(link), strings.pastSessionShareSubject)
              onClose()
            }
          },
          supporting = strings.pastSessionShareUnavailable.takeIf { card.shareLink == null },
        )
      } else {
        // Legacy MobileActiveSessionActionsBottomSheet: Add note, on mobile sessions only.
        ActionRow(Res.drawable.ic_add_notes, strings.notesAdd, color, onAddNote)
      }
      // My Data's CSV Export sheet. A recording mobile session is created on the server as it uploads; until
      // then the server answers 400 and the sheet says "upload pending", as legacy does.
      ActionRow(Res.drawable.ic_ios_share, strings.sessionExportCsv, color, onExport, chevron = true)
    }
  }
}
