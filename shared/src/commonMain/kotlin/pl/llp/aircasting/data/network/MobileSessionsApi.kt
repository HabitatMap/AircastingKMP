package pl.llp.aircasting.data.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlin.time.Instant

class MobileSessionsApi(private val client: HttpClient) {
  /**
   * One page of the signed-in user's mobile sessions, newest upload first. Authoritative: walked to the
   * last page (docs/SYNC.md §3). 500 is the server's page maximum; same timeout as the fixed list.
   */
  suspend fun listSessions(
    userToken: String,
    page: Int = 1,
    perPage: Int = 500,
  ): MobileSessionListResponseDto = client.get(ApiEndpoints.V3MobileSessions) {
    aircastingBearerAuth(userToken)
    parameter("page", page)
    parameter("per_page", perPage)
    timeout {
      requestTimeoutMillis = LIST_TIMEOUT_MS
      socketTimeoutMillis = LIST_TIMEOUT_MS
    }
  }
    .body()

  /** Create a mobile session before recording begins. */
  suspend fun createSession(
    userToken: String,
    request: CreateMobileSessionRequestDto,
  ): CreateMobileSessionResponseDto = client.post(ApiEndpoints.V3MobileSessions) {
    aircastingBearerAuth(userToken)
    contentType(ContentType.Application.Json)
    setBody(request)
  }
    .body()

  /** Fetch details for one mobile session by UUID. */
  suspend fun getSession(userToken: String, uuid: String): MobileSessionSummaryDto =
    client.get(ApiEndpoints.v3MobileSession(uuid)) {
      aircastingBearerAuth(userToken)
    }
      .body()

  /** Update title, tags, or crowd contribution status. */
  suspend fun updateSession(
    userToken: String,
    uuid: String,
    request: UpdateMobileSessionRequestDto,
  ): MobileSessionSummaryDto = client.patch(ApiEndpoints.v3MobileSession(uuid)) {
    aircastingBearerAuth(userToken)
    contentType(ContentType.Application.Json)
    setBody(request)
  }
    .body()

  /** Delete a mobile session. */
  suspend fun deleteSession(userToken: String, uuid: String) {
    client.delete(ApiEndpoints.v3MobileSession(uuid)) {
      aircastingBearerAuth(userToken)
    }
  }

  /** Declare the recording over at [finishedAt] — the moment the user stopped, by the phone clock. */
  suspend fun finishSession(userToken: String, uuid: String, finishedAt: Instant) {
    client.post(ApiEndpoints.v3MobileSessionFinish(uuid)) {
      aircastingBearerAuth(userToken)
      contentType(ContentType.Application.Json)
      setBody(FinishMobileSessionRequestDto(finishedAt.toEpochMilliseconds()))
    }
  }

  /** One stream's readings. Both bounds inclusive, true UTC, at most 12 h apart. Oldest first. */
  suspend fun measurements(
    userToken: String, uuid: String, sensorName: String, start: Instant, end: Instant,
  ): List<MobileMeasurementDto> = client.get(ApiEndpoints.v3MobileSessionMeasurements(uuid)) {
    aircastingBearerAuth(userToken)
    parameter("sensor_name", sensorName)
    parameter("start_time", start.toEpochMilliseconds())
    parameter("end_time", end.toEpochMilliseconds())
  }.body()

  /** Upload recorded binary measurements for a mobile session. */
  suspend fun uploadMeasurementsBinary(
    userToken: String,
    uuid: String,
    binaryData: ByteArray,
  ) {
    client.post(ApiEndpoints.v3MobileSessionMeasurements(uuid)) {
      aircastingBearerAuth(userToken)
      contentType(ContentType.Application.OctetStream)
      setBody(binaryData)
    }
  }
  // --- Notes ---
  /** List all notes attached to a mobile session. */
  suspend fun listNotes(userToken: String, uuid: String): List<NoteDto> =
    client.get(ApiEndpoints.v3MobileSessionNotes(uuid)) {
      aircastingBearerAuth(userToken)
    }
      .body()

  /** A note's photo: `photo_location` is a full URL (600 px max), no auth. */
  suspend fun notePhoto(url: String): ByteArray = client.get(url).body()

  /** Add a note; a photo rides along base64-encoded in the same JSON body. */
  suspend fun addNote(userToken: String, uuid: String, note: CreateNoteRequestDto): NoteDto =
    client.post(ApiEndpoints.v3MobileSessionNotes(uuid)) {
      aircastingBearerAuth(userToken)
      contentType(ContentType.Application.Json)
      setBody(note)
    }
      .body()

  /** Edit text of an existing note. */
  suspend fun editNote(
    userToken: String,
    uuid: String,
    noteId: Long,
    text: String,
  ): NoteDto = client.patch(ApiEndpoints.v3MobileSessionNote(uuid, noteId)) {
    aircastingBearerAuth(userToken)
    contentType(ContentType.Application.Json)
    setBody(mapOf("text" to text))
  }
    .body()

  /** Delete a note by ID. */
  suspend fun deleteNote(userToken: String, uuid: String, noteId: Long) {
    client.delete(ApiEndpoints.v3MobileSessionNote(uuid, noteId)) {
      aircastingBearerAuth(userToken)
    }
  }

  private companion object {
    const val LIST_TIMEOUT_MS = 20_000L
  }
}