package pl.llp.aircasting.battery

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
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
  fun openSettings() = context.startActivity(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
  )
  val launchedAt = remember { mutableLongStateOf(0L) }
  val pendingAnswer = remember { mutableStateOf<(() -> Unit)?>(null) }
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
    granted.value = ok
    val onAnswered = pendingAnswer.value
    pendingAnswer.value = null
    // As in rememberLocationPermission: a refusal back within moments, with no rationale due, means
    // no prompt was shown, so the settings page is the only way left.
    val blocked = !ok &&
      SystemClock.elapsedRealtime() - launchedAt.longValue < PromptNotShownWithinMs &&
      (context as? Activity)?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
      } == false
    if (blocked) openSettings() else onAnswered?.invoke()
  }
  return remember(launcher) {
    object : NotificationPermission {
      override val granted get() = granted.value
      override fun request(onAnswered: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          pendingAnswer.value = onAnswered
          launchedAt.longValue = SystemClock.elapsedRealtime()
          launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
          openSettings()
        }
      }
    }
  }
}

private const val PromptNotShownWithinMs = 500
