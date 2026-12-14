package pl.llp.aircasting.settings.account

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.local.db.AppDatabase

sealed interface SignOutResult {
  data object Done : SignOutResult
  /** A mobile session is still recording or waiting to reconnect: the user stops it first. */
  data object Recording : SignOutResult
  /** Something didn't reach the server; signing out now deletes it from this phone. */
  data object NotUploaded : SignOutResult
}

interface AccountSignOut {
  suspend operator fun invoke(discardUnsent: Boolean): SignOutResult
}

/**
 * Legacy `LogoutService.logout`: upload, then sign out ([pl.llp.aircasting.data.local.AccountDataWiper]
 * then clears the DB). Unlike legacy, a running recording blocks it, and a failed upload is reported, not
 * wiped silently. [uploadAll] must run while the token is still there: the uploaders skip without one.
 */
class UploadingSignOut(
  private val db: AppDatabase,
  private val uploadAll: suspend () -> Boolean,
  private val auth: AuthSession,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AccountSignOut {
  override suspend fun invoke(discardUnsent: Boolean): SignOutResult {
    val recording = withContext(ioDispatcher) { db.mobileSessionQueries.countRecording().executeAsOne() }
    if (recording > 0) return SignOutResult.Recording
    if (!discardUnsent && !uploadAll()) return SignOutResult.NotUploaded
    auth.end()
    return SignOutResult.Done
  }
}
