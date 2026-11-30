package pl.llp.aircasting.data.network

import co.touchlab.kermit.Logger
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.mydata.SessionEdits

/**
 * `PATCH /api/v3/{mobile,fixed}_sessions/{uuid}` with `title` and `tag_list`, then the local row. Online
 * only, like legacy (`SessionManager.updateSession` writes the row on success; the sheet refuses offline):
 * the server keeps its own copy, and a fixed list sync would overwrite a change it never got.
 */
class RemoteSessionEdits(
  private val sessions: SessionRepository,
  private val mobileApi: MobileSessionsApi,
  private val fixedApi: FixedSessionsApi,
  private val auth: AuthSession,
) : SessionEdits {
  private val log = Logger.withTag("SessionEdits")

  override suspend fun save(uuid: String, name: String, tags: List<String>): Boolean {
    val session = sessions.find(uuid) ?: return false
    val token = auth.state.value.tokenOrNull ?: return false
    val tagList = tags.joinToString(" ")
    try {
      when (session.type) {
        SessionType.MOBILE -> mobileApi.updateSession(token, uuid, UpdateMobileSessionRequestDto(title = name, tagList = tagList))
        SessionType.FIXED -> fixedApi.updateTags(token, uuid, tagList, title = name)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: ClientRequestException) {
      // 404: a mobile session not created there yet (its create sends the new name), or deleted there.
      if (e.response.status != HttpStatusCode.NotFound) return false.also { log.w(e) { "$uuid: edit refused" } }
    } catch (e: Exception) {
      log.w(e) { "$uuid: edit failed" }
      return false
    }
    sessions.updateDetails(uuid, name, tags)
    return true
  }
}
