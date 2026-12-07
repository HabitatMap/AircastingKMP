package pl.llp.aircasting.record

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

// Android 12+ only grants fine location when coarse is asked for alongside it.
private val Permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

@Composable
actual fun rememberLocationPermission(): LocationPermission {
  val context = LocalContext.current
  fun check() = Permissions.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
  val granted = remember { mutableStateOf(check()) }
  // Picks up a grant given in the app's settings page.
  LifecycleResumeEffect(Unit) {
    granted.value = check()
    onPauseOrDispose {}
  }
  val launchedAt = remember { mutableLongStateOf(0L) }
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
    granted.value = results.values.any { it }
    // Android has no "blocked" query: a refusal back within moments, with no rationale due, means
    // no prompt was shown, so the app's settings page is the only way left.
    val blocked = !granted.value &&
      SystemClock.elapsedRealtime() - launchedAt.longValue < PromptNotShownWithinMs &&
      (context as? Activity)?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Permissions[0]) } == false
    if (blocked) {
      context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
  }
  return remember(launcher) {
    object : LocationPermission {
      override val granted get() = granted.value
      override fun request() {
        launchedAt.longValue = SystemClock.elapsedRealtime()
        launcher.launch(Permissions)
      }
    }
  }
}

private const val PromptNotShownWithinMs = 500
