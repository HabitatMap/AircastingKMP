package pl.llp.aircasting.record

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices as PlayLocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

@Composable
actual fun rememberLocationServices(): LocationServices {
  val context = LocalContext.current
  val locationManager = remember { context.getSystemService(LocationManager::class.java) }
  val on = remember { mutableStateOf(LocationManagerCompat.isLocationEnabled(locationManager)) }
  // Follows the quick-settings tile and the dialog below alike.
  DisposableEffect(locationManager) {
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) {
        on.value = LocationManagerCompat.isLocationEnabled(locationManager)
      }
    }
    ContextCompat.registerReceiver(
      context,
      receiver,
      IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    onDispose { context.unregisterReceiver(receiver) }
  }
  // The system "Turn on location?" dialog (legacy LocationHelper.checkLocationServicesSettings).
  // Its result needs no reading: the receiver above sees location come on.
  val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {}

  return remember(enable) {
    object : LocationServices {
      override val off get() = !on.value
      override fun turnOn() {
        val request = LocationSettingsRequest.Builder()
          .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 10_000).build())
          .setAlwaysShow(true)
          .build()
        PlayLocationServices.getSettingsClient(context).checkLocationSettings(request)
          .addOnFailureListener { e ->
            if (e is ResolvableApiException) enable.launch(IntentSenderRequest.Builder(e.resolution).build())
            else context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
          }
      }
    }
  }
}
