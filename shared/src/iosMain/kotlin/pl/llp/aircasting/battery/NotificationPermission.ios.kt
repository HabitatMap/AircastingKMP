package pl.llp.aircasting.battery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

@Composable
actual fun rememberNotificationPermission(): NotificationPermission {
  val center = remember { UNUserNotificationCenter.currentNotificationCenter() }
  val granted = remember { mutableStateOf(false) }
  // iOS answers the status asynchronously; re-read on resume to pick up a change made in Settings.
  LifecycleResumeEffect(Unit) {
    center.getNotificationSettingsWithCompletionHandler { settings ->
      val allowed = settings?.authorizationStatus.let {
        it == UNAuthorizationStatusAuthorized || it == UNAuthorizationStatusProvisional
      }
      // The callback lands on an arbitrary queue; snapshot state must be written on main.
      dispatch_async(dispatch_get_main_queue()) { granted.value = allowed }
    }
    onPauseOrDispose {}
  }
  return remember(center) {
    object : NotificationPermission {
      override val granted get() = granted.value
      // Once denied, iOS answers at once without a prompt; the session then starts all the same.
      override fun request(onAnswered: () -> Unit) {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { ok, _ ->
          dispatch_async(dispatch_get_main_queue()) {
            granted.value = ok
            onAnswered()
          }
        }
      }
    }
  }
}
