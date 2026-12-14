package pl.llp.aircasting.scan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import pl.llp.aircasting.bluetooth.BluetoothAuthorization
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerAuthorizationNotDetermined
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString

@Composable
actual fun rememberBluetoothPermission(): BluetoothPermission {
  val status = BluetoothAuthorization.status.collectAsState()
  // A change made in Settings reaches no delegate: re-read when the app comes back.
  LifecycleResumeEffect(Unit) {
    BluetoothAuthorization.refresh()
    onPauseOrDispose {}
  }
  return remember {
    object : BluetoothPermission {
      override val granted get() = status.value == CBManagerAuthorizationAllowedAlways

      // iOS asks once; after a refusal only Settings can grant it.
      override fun request() {
        if (status.value == CBManagerAuthorizationNotDetermined) {
          BluetoothAuthorization.request()
        } else {
          val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
          UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
        }
      }
    }
  }
}
