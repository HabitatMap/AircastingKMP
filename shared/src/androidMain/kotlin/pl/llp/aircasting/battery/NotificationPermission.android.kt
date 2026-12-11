package pl.llp.aircasting.battery

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

@Composable
actual fun rememberNotificationPermission(): NotificationPermission {
  val context = LocalContext.current
  // Covers both the Android 13 grant and notifications switched off in the app's settings.
  fun check() = NotificationManagerCompat.from(context).areNotificationsEnabled()
  val granted = remember { mutableStateOf(check()) }
  // Picks up notifications switched on in the app's settings.
  LifecycleResumeEffect(Unit) {
    granted.value = check()
    onPauseOrDispose {}
  }
  val pendingAnswer = remember { mutableStateOf<(() -> Unit)?>(null) }
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
    granted.value = ok
    pendingAnswer.value?.invoke()
    pendingAnswer.value = null
  }
  return remember(launcher) {
    object : NotificationPermission {
      override val granted get() = granted.value
      override fun request(onAnswered: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          pendingAnswer.value = onAnswered
          launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
          context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
          )
        }
      }
    }
  }
}
