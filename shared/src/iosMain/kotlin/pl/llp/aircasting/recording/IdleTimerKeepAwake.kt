package pl.llp.aircasting.recording

import platform.UIKit.UIApplication
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * iOS has no wake lock: keep the screen from locking while the sync wizard runs. UIKit is
 * main-thread only, hence the hop.
 */
class IdleTimerKeepAwake : KeepAwake {
  override fun acquire() = setIdleTimerDisabled(true)
  override fun release() = setIdleTimerDisabled(false)

  private fun setIdleTimerDisabled(disabled: Boolean) {
    dispatch_async(dispatch_get_main_queue()) { UIApplication.sharedApplication.idleTimerDisabled = disabled }
  }
}
