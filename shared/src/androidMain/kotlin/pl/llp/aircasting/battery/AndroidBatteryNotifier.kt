package pl.llp.aircasting.battery

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.shared.R

/**
 * Legacy `BatteryLevelService`'s notification: one ongoing notification, its own from the session's.
 * Quiet updates go to a low-importance channel; the low-battery alert reposts it on a high-importance
 * one, with sound and vibration. The next quiet update moves it back.
 */
class AndroidBatteryNotifier(private val context: Context) : BatteryNotifier {
  private val manager = NotificationManagerCompat.from(context)

  override fun show(notice: BatteryNotice, strings: Strings) {
    // Without the grant (Android 13+) notify() is dropped anyway; checking keeps it from throwing.
    if (!canPost()) return
    createChannels(strings)
    val builder = if (notice.alert) {
      NotificationCompat.Builder(context, AlertChannelId)
        .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
    } else {
      NotificationCompat.Builder(context, LevelChannelId)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
    }
    val notification = builder
      .setContentTitle(strings.batteryNotificationTitle)
      .setContentText(notice.text(strings))
      .setSmallIcon(R.drawable.ic_notification_battery)
      .setOngoing(true)
      .build()
    manager.notify(NotificationId, notification)
  }

  override fun clear() = manager.cancel(NotificationId)

  private fun canPost() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

  /** Created on each show: re-creating updates the names, so they follow the app's language. */
  private fun createChannels(strings: Strings) {
    context.getSystemService(NotificationManager::class.java).createNotificationChannels(
      listOf(
        NotificationChannel(LevelChannelId, strings.batteryChannelName, NotificationManager.IMPORTANCE_LOW)
          .apply { description = strings.batteryChannelDescription },
        NotificationChannel(AlertChannelId, strings.batteryAlertChannelName, NotificationManager.IMPORTANCE_HIGH)
          .apply { description = strings.batteryAlertChannelDescription },
      ),
    )
  }

  private companion object {
    // Legacy BatteryLevelService's ids.
    const val LevelChannelId = "BatteryLevel"
    const val AlertChannelId = "BatteryAlert"
    const val NotificationId = 102
  }
}
