package pl.llp.aircasting.record

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable

/** Whether the app may read the phone's location, followed live, and a way to ask. */
@Stable
interface LocationPermission {
  val granted: Boolean

  /** Shows the system prompt; once the user has blocked it, opens the app's settings instead. */
  fun request()
}

@Composable
expect fun rememberLocationPermission(): LocationPermission
