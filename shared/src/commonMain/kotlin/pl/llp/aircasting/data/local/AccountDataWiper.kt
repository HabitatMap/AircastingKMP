package pl.llp.aircasting.data.local

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.local.db.AppDatabase

/**
 * Legacy `LogoutService.clearDatabase`: whenever no one is signed in (also at launch), deletes everything
 * that belongs to an account, so the next one starts empty. That is every session (with its streams,
 * readings, notes and pending uploads) and the user's threshold edits. The server's threshold defaults
 * stay. Uploading first is the sign-out flow's job.
 */
class AccountDataWiper(
  private val auth: AuthSession,
  private val db: AppDatabase,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  /** Never returns. */
  suspend fun wipeWhenSignedOut() {
    auth.state.map { it.tokenOrNull == null }.distinctUntilChanged().filter { it }.collect {
      log.i { "signed out: wiping account data" }
      withContext(ioDispatcher) {
        db.transaction {
          db.sessionQueries.deleteAllSessions()
          db.sensorThresholdQueries.deleteAllOverrides()
        }
      }
    }
  }

  private companion object {
    val log = Logger.withTag("AccountDataWiper")
  }
}
