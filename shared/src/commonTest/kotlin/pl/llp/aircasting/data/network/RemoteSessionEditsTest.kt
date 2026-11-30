package pl.llp.aircasting.data.network

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Name and tags: PATCH on the server first, then the local row. */
class RemoteSessionEditsTest {
  private val requests = mutableListOf<HttpRequestData>()
  private var status = HttpStatusCode.OK
  private val sessions = FakeSessions()

  @Test
  fun a_mobile_session_is_patched_with_title_and_space_separated_tags_then_stored() = runTest {
    sessions.row = SESSION

    assertTrue(edits().save(UUID, "Evening walk", listOf("home", "dog")))

    val request = requests.single()
    assertEquals(HttpMethod.Patch, request.method)
    assertEquals("/api/v3/mobile_sessions/$UUID", request.url.encodedPath)
    val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
    assertEquals("Evening walk", body["title"]?.jsonPrimitive?.content)
    assertEquals("home dog", body["tag_list"]?.jsonPrimitive?.content)
    assertEquals("Evening walk" to listOf("home", "dog"), sessions.row.name to sessions.row.tags)
  }

  @Test
  fun a_fixed_session_goes_to_the_fixed_endpoint() = runTest {
    sessions.row = SESSION.copy(type = SessionType.FIXED)

    assertTrue(edits().save(UUID, "Garden", emptyList()))

    assertEquals("/api/v3/fixed_sessions/$UUID", requests.single().url.encodedPath)
    assertEquals("Garden", sessions.row.name)
  }

  /** Not on the server yet (its create will carry the new name), or deleted there: the phone's copy still changes. */
  @Test
  fun not_found_on_the_server_still_saves_here() = runTest {
    status = HttpStatusCode.NotFound
    sessions.row = SESSION

    assertTrue(edits().save(UUID, "Evening walk", emptyList()))

    assertEquals("Evening walk", sessions.row.name)
  }

  @Test
  fun a_server_error_changes_nothing_here() = runTest {
    status = HttpStatusCode.ServiceUnavailable
    sessions.row = SESSION

    assertFalse(edits().save(UUID, "Evening walk", emptyList()))

    assertEquals("Morning ride", sessions.row.name)
  }

  private fun edits(): RemoteSessionEdits {
    val engine = MockEngine { request ->
      requests += request
      if (status != HttpStatusCode.OK) respondError(status)
      else respond(SUMMARY_JSON, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }
    val client = createAircastingHttpClient(engine)
    val auth = StoredAuthSession(MapSettings()).apply { start("tok", AccountProfile("u", "u@example.com")) }
    return RemoteSessionEdits(sessions, MobileSessionsApi(client), FixedSessionsApi(client), auth)
  }

  private class FakeSessions : SessionRepository {
    lateinit var row: Session
    override suspend fun find(uuid: String) = row.takeIf { it.uuid == uuid }
    override suspend fun updateDetails(uuid: String, name: String, tags: List<String>) {
      row = row.copy(name = name, tags = tags)
    }
    override suspend fun insert(session: Session) = error("unused")
    override suspend fun markFinishedOnServer(uuid: String) = error("unused")
    override suspend fun setShareUrl(uuid: String, shareUrl: String) = error("unused")
    override fun observe(uuid: String): Flow<Session?> = error("unused")
    override fun observeAll(): Flow<List<Session>> = error("unused")
    override suspend fun updateStatus(uuid: String, status: SessionStatus) = error("unused")
    override suspend fun finish(uuid: String, endTime: Instant) = error("unused")
    override suspend fun delete(uuid: String) = error("unused")
    override fun observeAwaitingFinish(): Flow<List<String>> = error("unused")
    override fun observeDeleted(): Flow<List<String>> = error("unused")
  }

  private companion object {
    const val UUID = "8d7a3f2e-0000-4000-8000-000000000001"
    // The PATCH answer's body is ignored; it only has to parse for the mobile endpoint.
    const val SUMMARY_JSON = """{"uuid":"$UUID","title":"Evening walk","time_zone":"Europe/Warsaw"}"""
    val SESSION = Session(
      uuid = UUID,
      type = SessionType.MOBILE,
      status = SessionStatus.FINISHED,
      name = "Morning ride",
      tags = listOf("bike"),
      startTime = Instant.parse("2026-10-19T08:00:00Z"),
      endTime = Instant.parse("2026-10-19T08:30:00Z"),
      timeZone = "Europe/Warsaw",
      measurementInterval = 1.seconds,
    )
  }
}
