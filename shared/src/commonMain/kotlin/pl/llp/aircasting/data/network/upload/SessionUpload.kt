package pl.llp.aircasting.data.network.upload

import co.touchlab.kermit.Logger
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.network.FixedSessionsApi
import pl.llp.aircasting.data.network.MobileSessionsApi
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionType

/**
 * One session's outstanding server work, as the upload loop sees it. A session deleted on the phone gets
 * its DELETE and is then purged here, along with whatever it still had to upload. Any other session goes
 * to [mobile]. Fixed sessions only ever come here as tombstones: the AirBeam uploads their data itself.
 *
 * Deleting through the loop, not straight from the screen, makes it work offline, and the loop's single
 * pass at a time means a DELETE never races the same session's create.
 */
class SessionUpload(
  private val sessions: SessionRepository,
  private val mobileApi: MobileSessionsApi,
  private val fixedApi: FixedSessionsApi,
  private val mobile: SessionUploader,
  private val auth: AuthSession,
) : SessionUploader {
  private val log = Logger.withTag("SessionUpload")

  override suspend fun upload(sessionUuid: String) {
    val session = sessions.find(sessionUuid) ?: return
    if (!session.isDeleted) return mobile.upload(sessionUuid)

    val token = auth.state.value.tokenOrNull ?: return
    try {
      when (session.type) {
        SessionType.MOBILE -> mobileApi.deleteSession(token, sessionUuid)
        SessionType.FIXED -> fixedApi.deleteSession(token, sessionUuid)
      }
    } catch (e: ClientRequestException) {
      // 404: never created there (stopped offline before its first upload), or deleted on the web already.
      if (e.response.status != HttpStatusCode.NotFound) throw e
    }
    sessions.delete(sessionUuid)
    log.i { "$sessionUuid: deleted on the server" }
  }
}
