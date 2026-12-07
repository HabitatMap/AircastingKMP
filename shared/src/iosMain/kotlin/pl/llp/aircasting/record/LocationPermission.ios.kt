package pl.llp.aircasting.record

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import platform.CoreLocation.CLAuthorizationStatus
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.darwin.NSObject

@Composable
actual fun rememberLocationPermission(): LocationPermission {
  val manager = remember { CLLocationManager() }
  val status = remember { mutableStateOf(manager.authorizationStatus) }
  DisposableEffect(manager) {
    val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
      override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
        status.value = manager.authorizationStatus
      }
    }
    manager.delegate = delegate
    // CLLocationManager holds its delegate weakly — referencing it here keeps it alive until disposed.
    onDispose { manager.delegate = null }
  }
  return remember(manager) {
    object : LocationPermission {
      override val granted get() = status.value.isGranted()
      // iOS prompts once; after a refusal only Settings can grant it.
      override fun request() {
        if (status.value == kCLAuthorizationStatusNotDetermined) {
          manager.requestWhenInUseAuthorization()
        } else {
          val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
          UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
        }
      }
    }
  }
}

private fun CLAuthorizationStatus.isGranted() =
  this == kCLAuthorizationStatusAuthorizedWhenInUse || this == kCLAuthorizationStatusAuthorizedAlways
