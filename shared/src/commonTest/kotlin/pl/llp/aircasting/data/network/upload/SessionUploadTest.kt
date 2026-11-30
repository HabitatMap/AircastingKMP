package pl.llp.aircasting.data.network.upload

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.ServerResponseException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.network.FixedSessionsApi
import pl.llp.aircasting.data.network.MobileSessionsApi
import pl.llp.aircasting.data.network.createAircastingHttpClient
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** A session deleted on the phone: DELETE on the server, then purge here. Anything else: the mobile upload. */
class SessionUploadTest {

  private val requests = mutableListOf<HttpRequestData>()
  private var deleteStatus = HttpStatusCode.NoContent
  private val sessions = FakeSessions()
  private val mobile = RecordingUploader()

  @Test
  fun a_deleted_mobile_session_is_deleted_on_the_server_then_purged_and_not_uploaded() = runTest {
    sessions.rows[UUID] = SESSION.copy(isDeleted = true)

    upload().upload(UUID)

    val request = requests.single()
    assertEquals(HttpMethod.Delete, request.method)
    assertEquals("/api/v3/mobile_sessions/$UUID", request.url.encodedPath)
    assertNull(sessions.rows[UUID])
    assertEquals(emptyList(), mobile.uploads)
  }

  @Test
  fun a_deleted_fixed_session_goes_to_the_fixed_endpoint() = runTest {
    sessions.rows[UUID] = SESSION.copy(type = SessionType.FIXED, isDeleted = true)

    upload().upload(UUID)

    assertEquals("/api/v3/fixed_sessions/$UUID", requests.single().url.encodedPath)
    assertNull(sessions.rows[UUID])
  }

  /** Never created there (stopped offline before its first upload), or already deleted on the web. */
  @Test
  fun not_found_on_the_server_counts_as_deleted() = runTest {
    deleteStatus = HttpStatusCode.NotFound
    sessions.rows[UUID] = SESSION.copy(isDeleted = true)

    upload().upload(UUID)

    assertNull(sessions.rows[UUID])
  }

  @Test
  fun a_failed_delete_keeps_the_tombstone_for_the_next_pass() = runTest {
    deleteStatus = HttpStatusCode.ServiceUnavailable
    sessions.rows[UUID] = SESSION.copy(isDeleted = true)

    assertFailsWith<ServerResponseException> { upload().upload(UUID) }

    assertNotNull(sessions.rows[UUID])
  }

  @Test
  fun signed_out_the_tombstone_waits() = runTest {
    sessions.rows[UUID] = SESSION.copy(isDeleted = true)

    upload(token = null).upload(UUID)

    assertTrue(requests.isEmpty())
    assertNotNull(sessions.rows[UUID])
  }

  @Test
  fun a_session_not_deleted_goes_to_the_mobile_upload() = runTest {
    sessions.rows[UUID] = SESSION

    upload().upload(UUID)

    assertEquals(listOf(UUID), mobile.uploads)
    assertTrue(requests.isEmpty())
  }

  private fun upload(token: String? = "tok-123"): SessionUpload {
    val engine = MockEngine { request ->
      requests += request
      if (deleteStatus.value < 300) respond("", deleteStatus) else respondError(deleteStatus)
    }
    val client = createAircastingHttpClient(engine)
    val auth = StoredAuthSession(MapSettings()).apply { token?.let { start(it, AccountProfile("u", "u@example.com")) } }
    return SessionUpload(sessions, MobileSessionsApi(client), FixedSessionsApi(client), mobile, auth)
  }

  private class RecordingUploader : SessionUploader {
    val uploads = mutableListOf<String>()
    override suspend fun upload(sessionUuid: String) { uploads += sessionUuid }
  }

  private class FakeSessions : SessionRepository {
    val rows = mutableMapOf<String, Session>()
    override suspend fun find(uuid: String) = rows[uuid]
    override suspend fun delete(uuid: String) { rows -= uuid }
    override suspend fun insert(session: Session) = error("unused")
    override suspend fun markFinishedOnServer(uuid: String) = error("unused")
    override fun observe(uuid: String): Flow<Session?> = error("unused")
    override fun observeAll(): Flow<List<Session>> = error("unused")
    override suspend fun updateStatus(uuid: String, status: SessionStatus) = error("unused")
    override suspend fun finish(uuid: String, endTime: Instant) = error("unused")
    override fun observeAwaitingFinish(): Flow<List<String>> = error("unused")
    override fun observeDeleted(): Flow<List<String>> = error("unused")
    override suspend fun updateDetails(uuid: String, name: String, tags: List<String>) = error("unused")
    override suspend fun setShareUrl(uuid: String, shareUrl: String) = error("unused")
  }

  private companion object {
    const val UUID = "8d7a3f2e-0000-4000-8000-000000000001"
    val SESSION = Session(
      uuid = UUID,
      type = SessionType.MOBILE,
      status = SessionStatus.FINISHED,
      name = "Morning ride",
      tags = emptyList(),
      startTime = Instant.parse("2026-10-19T08:00:00Z"),
      endTime = Instant.parse("2026-10-19T08:30:00Z"),
      timeZone = "Europe/Warsaw",
      measurementInterval = 1.seconds,
    )
  }
}
