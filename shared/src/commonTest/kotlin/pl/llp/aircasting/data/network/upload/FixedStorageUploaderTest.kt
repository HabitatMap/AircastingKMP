package pl.llp.aircasting.data.network.upload

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.network.FixedSessionsApi
import pl.llp.aircasting.data.network.createAircastingHttpClient
import pl.llp.aircasting.domain.session.FixedReading
import pl.llp.aircasting.domain.session.FixedUploadQueue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class FixedStorageUploaderTest {
  private val requests = mutableListOf<HttpRequestData>()
  private val queue = FakeFixedUploadQueue()

  @Test
  fun queued_readings_go_with_the_servers_sensor_type_ids_and_leave_the_queue() = runTest {
    queue.rows += reading(PM25, second = 0, value = 7.0)

    val results = uploader().uploadAll()

    assertEquals(mapOf(UUID to FixedUploadResult.Uploaded), results)
    val post = requests.single { it.method == HttpMethod.Post }
    assertEquals("/api/v3/fixed_sessions/$UUID/measurements", post.url.encodedPath)
    assertEquals("Bearer tok-123", post.headers[HttpHeaders.Authorization])
    assertContentEquals(FixedMeasurementPayload.encode(listOf(FixedFrame(T0, sensorTypeId = 3, value = 7.0))), post.bodyBytes())
    assertTrue(queue.rows.isEmpty())
  }

  @Test
  fun a_full_batch_triggers_another_request() = runTest {
    queue.rows += List(FixedMeasurementPayload.MaxFrames + 1) { reading(PM25, second = it) }

    uploader().uploadAll()

    assertEquals(2, requests.count { it.method == HttpMethod.Post })
    assertTrue(queue.rows.isEmpty())
  }

  @Test
  fun readings_of_a_stream_without_sensor_type_id_stay_queued_and_the_rest_go() = runTest {
    val orphan = reading(PM1, second = 0)
    queue.rows += listOf(orphan, reading(PM25, second = 0))

    assertEquals(mapOf(UUID to FixedUploadResult.Unsendable), uploader().uploadAll())
    assertEquals(1, requests.count { it.method == HttpMethod.Post })
    assertEquals(listOf(orphan), queue.rows)
  }

  @Test
  fun a_session_not_on_the_server_is_dropped_without_uploading() = runTest {
    queue.rows += reading(PM25, second = 0)

    assertEquals(mapOf(UUID to FixedUploadResult.NotOnServer), uploader(lookup = HttpStatusCode.NotFound).uploadAll())
    assertTrue(requests.none { it.method == HttpMethod.Post })
    assertTrue(queue.rows.isEmpty())
  }

  @Test
  fun a_failed_upload_is_reported_and_keeps_the_readings_queued() = runTest {
    queue.rows += reading(PM25, second = 0)

    val results = uploader(upload = HttpStatusCode.ServiceUnavailable).uploadAll()

    assertEquals(mapOf(UUID to FixedUploadResult.Failed), results)
    assertEquals(1, queue.rows.size)
  }

  @Test
  fun signed_out_sends_nothing_and_keeps_the_readings_queued() = runTest {
    queue.rows += reading(PM25, second = 0)

    assertEquals(mapOf(UUID to FixedUploadResult.SignedOut), uploader(token = null).uploadAll())
    assertTrue(requests.isEmpty())
    assertEquals(1, queue.rows.size)
  }

  private fun uploader(
    lookup: HttpStatusCode = HttpStatusCode.OK,
    upload: HttpStatusCode = HttpStatusCode.OK,
    token: String? = "tok-123",
  ): FixedStorageUploader {
    val engine = MockEngine { request ->
      requests += request
      val status = if (request.method == HttpMethod.Get) lookup else upload
      when {
        status != HttpStatusCode.OK -> respondError(status)
        request.method == HttpMethod.Get -> respond(SESSION_JSON, status, headersOf(HttpHeaders.ContentType, "application/json"))
        else -> respond("")
      }
    }
    return FixedStorageUploader(
      api = FixedSessionsApi(createAircastingHttpClient(engine)),
      queue = queue,
      auth = StoredAuthSession(MapSettings()).apply { token?.let { start(it, AccountProfile("u", "u@example.com")) } },
    )
  }

  private fun reading(sensorName: String, second: Int, value: Double = 10.0) =
    FixedReading(UUID, sensorName, T0 + second.seconds, value)

  private fun HttpRequestData.bodyBytes() = (body as OutgoingContent.ByteArrayContent).bytes()

  private companion object {
    const val UUID = "f1ed0000-0000-4000-8000-000000000001"
    const val PM25 = "AirBeam-PM2.5"
    const val PM1 = "AirBeam-PM1"
    val T0 = Instant.parse("2024-01-01T00:00:00Z")
    /** PM1 is a stream from before `/api/v3`: no sensor_type_id. */
    val SESSION_JSON = """
      {"uuid":"$UUID","title":"Balcony","time_zone":"Europe/Warsaw","streams":{
        "$PM25":{"sensor_name":"$PM25","unit_symbol":"µg/m³","sensor_type_id":3},
        "$PM1":{"sensor_name":"$PM1","unit_symbol":"µg/m³","sensor_type_id":null}}}
    """.trimIndent()
  }
}

/** Mirrors LocalFixedUploadQueue: oldest first, only the named streams; duplicates are not modelled. */
private class FakeFixedUploadQueue : FixedUploadQueue {
  val rows = mutableListOf<FixedReading>()
  override suspend fun enqueue(readings: List<FixedReading>) { rows += readings }
  override suspend fun sessions() = rows.map { it.sessionUuid }.distinct()
  override suspend fun pending(sessionUuid: String, sensorNames: Collection<String>, limit: Int) =
    rows.filter { it.sessionUuid == sessionUuid && it.sensorName in sensorNames }.sortedBy { it.time }.take(limit)
  override suspend fun acknowledge(readings: List<FixedReading>) { rows -= readings.toSet() }
  override suspend fun count(sessionUuid: String) = rows.count { it.sessionUuid == sessionUuid }.toLong()
  override suspend fun countAll() = rows.size.toLong()
  override suspend fun drop(sessionUuid: String) { rows.removeAll { it.sessionUuid == sessionUuid } }
}