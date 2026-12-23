package pl.llp.aircasting.data.network

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull

/** Asks the server whether the signed-in account has a session, mobile or fixed. */
class AccountSessions(
  private val mobile: MobileSessionsApi,
  private val fixed: FixedSessionsApi,
  private val auth: AuthSession,
) {
  /** False only when both endpoints answer 404. Null when signed out, offline or on any other failure. */
  suspend fun has(uuid: String): Boolean? {
    val token = auth.state.value.tokenOrNull ?: return null
    return try {
      confirmedGone(listOf(uuid)) { mobile.getSession(token, it) }.isEmpty() ||
        confirmedGone(listOf(uuid)) { fixed.getSession(token, it) }.isEmpty()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Logger.withTag("AccountSessions").w(e) { "$uuid: couldn't ask the server" }
      null
    }
  }
}
