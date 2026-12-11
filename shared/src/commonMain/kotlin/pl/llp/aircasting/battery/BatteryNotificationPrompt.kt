package pl.llp.aircasting.battery

import com.russhwolf.settings.Settings
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.record.NewSessionForm
import pl.llp.aircasting.record.RecordingMethod

/**
 * Whether Start first asks for notifications, so the battery ones can show. Legacy
 * `NewSessionController.handleBatteryServicePermissionsAndStartRecording`: only for a session the
 * battery is shown for, only while notifications are off, and never again once the user said no.
 */
class BatteryNotificationPrompt(private val settings: Settings) {

  fun shouldAsk(form: NewSessionForm, notificationsAllowed: Boolean): Boolean =
    form.method == RecordingMethod.AirBeamMobile &&
      form.device?.device is AirBeamDevice.Mini &&
      !notificationsAllowed &&
      !settings.getBoolean(KeyDismissed, false)

  /** The user declined; the session starts without asking again, now or later. */
  fun dismiss() = settings.putBoolean(KeyDismissed, true)
}

private const val KeyDismissed = "battery_notification_prompt_dismissed"
