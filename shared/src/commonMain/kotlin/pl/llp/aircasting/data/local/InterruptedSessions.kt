package pl.llp.aircasting.data.local

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import pl.llp.aircasting.data.local.db.AppDatabase
import pl.llp.aircasting.recording.PhoneMicDeviceId

/**
 * Mobile sessions still marked RECORDING from a process that was killed. Legacy
 * `SessionManager.updateMobileSessions`, also at app start.
 */
class InterruptedSessions(
  private val db: AppDatabase,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  /**
   * AirBeam sessions become DISCONNECTED: the device may still be recording, and a storage sync imports
   * only into those. Phone-mic ones finish at their last reading. Call before anything can record.
   */
  suspend fun recover() = withContext(ioDispatcher) {
    db.transaction {
      db.mobileSessionQueries.disconnectInterruptedAirBeam(PhoneMicDeviceId)
      db.mobileSessionQueries.finishInterruptedPhoneMic(PhoneMicDeviceId)
    }
  }
}
