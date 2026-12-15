package pl.llp.aircasting.recording

import android.content.Context
import android.os.PowerManager
import kotlin.time.Duration.Companion.minutes

/** A partial wake lock: the CPU keeps running with the screen off. Legacy held it 20 min at most. */
class WakeLockKeepAwake(context: Context) : KeepAwake {
  private val lock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AirCasting:StorageSync")
    .apply { setReferenceCounted(false) }

  override fun acquire() = lock.acquire(SafetyTimeout.inWholeMilliseconds)

  override fun release() {
    if (lock.isHeld) lock.release()
  }

  private companion object {
    /** Released by then even if [release] never runs (a crash mid-sync). */
    val SafetyTimeout = 20.minutes
  }
}
