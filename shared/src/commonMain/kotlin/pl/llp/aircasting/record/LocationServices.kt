package pl.llp.aircasting.record

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable

/** The phone's system-wide location switch, followed live, and a way to ask the user to flip it. */
@Stable
interface LocationServices {
  val off: Boolean

  /** Android shows the system "Turn on location?" dialog; iOS can only open the app's settings. */
  fun turnOn()
}

@Composable
expect fun rememberLocationServices(): LocationServices
