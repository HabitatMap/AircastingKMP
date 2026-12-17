package pl.llp.aircasting.battery

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import pl.llp.aircasting.i18n.LocalStrings

/** Whether the app may post notifications, and a way to ask. */
@Stable
interface NotificationPermission {
  val granted: Boolean

  /**
   * Shows the system prompt and calls [onAnswered] once the user has answered it. Where Android has
   * no prompt to show (12 and older, or refused for good) it opens the app's notification settings
   * and never calls back.
   */
  fun request(onAnswered: () -> Unit)
}

@Composable
expect fun rememberNotificationPermission(): NotificationPermission

/** Legacy `NotificationPermissionDialog`: why the battery needs notifications, before the system asks. */
@Composable
fun BatteryNotificationDialog(onAllow: () -> Unit, onDontAllow: () -> Unit, onDismiss: () -> Unit) {
  val strings = LocalStrings.current
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    title = { Text(strings.batteryNotificationPromptTitle) },
    text = { Text(strings.batteryNotificationPromptBody) },
    confirmButton = { TextButton(onClick = onAllow) { Text(strings.batteryNotificationPromptAllow) } },
    dismissButton = { TextButton(onClick = onDontAllow) { Text(strings.batteryNotificationPromptDontAllow) } },
  )
}
