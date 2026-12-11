package pl.llp.aircasting.battery

import co.touchlab.kermit.Logger
import pl.llp.aircasting.i18n.Strings
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

/**
 * iOS has no ongoing notification, so legacy iOS (`MeasurementsRecordingServices`) posted every
 * level as a banner and kept only the newest. Here every notice goes under one identifier, which
 * makes iOS replace the delivered one: level updates without sound, the low-battery alert with it.
 * Delivered while the app runs in the background thanks to the `bluetooth-central` background mode.
 */
class IosBatteryNotifier : BatteryNotifier {
  private val center = UNUserNotificationCenter.currentNotificationCenter()
  private val log = Logger.withTag("IosBatteryNotifier")

  /**
   * iOS drops notifications of the app in front unless a delegate lets them through. Held: the
   * center's reference is weak. `Sound` only plays for content that has one, i.e. the alert.
   */
  private val presentInForeground = object : NSObject(), UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
      center: UNUserNotificationCenter,
      willPresentNotification: UNNotification,
      withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) = withCompletionHandler(
      UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound,
    )
  }

  init {
    center.delegate = presentInForeground
  }

  override fun show(notice: BatteryNotice, strings: Strings) {
    val content = UNMutableNotificationContent().apply {
      setTitle(strings.batteryNotificationTitle)
      setBody(notice.text(strings))
      if (notice.alert) setSound(UNNotificationSound.defaultSound)
    }
    val request = UNNotificationRequest.requestWithIdentifier(NotificationId, content, trigger = null)
    center.addNotificationRequest(request) { error -> error?.let { log.w { "Battery notification not posted: ${it.localizedDescription}" } } }
  }

  override fun clear() = center.removeDeliveredNotificationsWithIdentifiers(listOf(NotificationId))

  private companion object {
    const val NotificationId = "battery-level"
  }
}
