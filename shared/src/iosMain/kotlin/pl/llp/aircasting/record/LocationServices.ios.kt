package pl.llp.aircasting.record

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.darwin.NSObject

@Composable
actual fun rememberLocationServices(): LocationServices {
  val off = remember { mutableStateOf(!CLLocationManager.locationServicesEnabled()) }
  // Switching Location Services system-wide changes every app's authorization, so this fires then too.
  DisposableEffect(Unit) {
    val manager = CLLocationManager()
    val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
      override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
        off.value = !CLLocationManager.locationServicesEnabled()
      }
    }
    manager.delegate = delegate
    // CLLocationManager holds its delegate weakly — referencing it here keeps it alive until disposed.
    onDispose { if (manager.delegate === delegate) manager.delegate = null }
  }
  return remember {
    object : LocationServices {
      override val off get() = off.value
      // No public URL opens Location Services itself; the app's settings page is the closest.
      override fun turnOn() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
      }
    }
  }
}
