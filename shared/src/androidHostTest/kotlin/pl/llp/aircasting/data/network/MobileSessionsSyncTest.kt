package pl.llp.aircasting.data.network

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.local.LocalPastSessionsRepository
import pl.llp.aircasting.data.local.testDatabase
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.mydata.StreamSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** The user's mobile sessions: the whole /api/v3/mobile_sessions list walked into the DB, for Past. */
class MobileSessionsSyncTest {
  private val db = testDatabase()
  private val requests = mutableListOf<HttpRequestData>()
  private val auth = StoredAuthSession(MapSettings())
  /** Walk answers by page number. */
  private var pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON))
  private var failingPage: Int? = null
  /** Uuids whose own GET answers 404: deleted on the server. */
  private var goneOnServer = emptySet<String>()
  private var measurementsJson = "[]"
  private var failingMeasurements = false
  private var notesJson = "[]"
  private var failingPhoto = false

  @Test
  fun the_walk_requests_every_page_with_the_user_token_and_a_20s_timeout() = runTest {
    auth.start("user-token", PROFILE)
    pages = listOf(
      listPage(page = 1, totalPages = 2, total = 2, SESSION_JSON),
      listPage(page = 2, totalPages = 2, total = 2, SESSION_JSON.withUuid("m2")),
    )

    val complete = sync().syncAll()

    assertEquals(true, complete)
    assertEquals(listOf("1", "2"), requests.map { it.url.parameters["page"] })
    assertEquals(setOf("/api/v3/mobile_sessions"), requests.map { it.url.encodedPath }.toSet())
    assertEquals("Bearer user-token", requests.first().headers[HttpHeaders.Authorization])
    assertEquals("500", requests.first().url.parameters["per_page"])
    assertEquals(20_000L, requests.first().getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis)
    assertEquals(setOf("m1", "m2"), past().map { it.session.uuid }.toSet())
  }

  @Test
  fun a_finished_session_from_the_server_shows_in_past_with_the_servers_average() = runTest {
    auth.start("user-token", PROFILE)

    sync().syncAll()

    val session = past().single()
    assertEquals("Commute", session.session.name)
    assertEquals(listOf("bike", "work"), session.session.tags)
    assertEquals(SessionType.MOBILE, session.session.type)
    assertEquals(SessionStatus.FINISHED, session.session.status)
    assertEquals("AirBeamMini", session.session.deviceModel)
    assertEquals("aa:bb", session.session.deviceId)
    assertEquals("Europe/Warsaw", session.session.timeZone)
    assertEquals(Instant.fromEpochMilliseconds(START), session.session.startTime)
    assertEquals(Instant.fromEpochMilliseconds(END), session.session.endTime)
    assertEquals("https://aircasting.org/s/m1", session.session.shareUrl)
    assertEquals(listOf(StreamSummary("AirBeamMini-PM2.5", "µg/m³", avg = 12.5)), session.streams)
  }

  @Test
  fun a_downloaded_session_is_not_picked_up_by_the_upload_loop() = runTest {
    auth.start("user-token", PROFILE)

    sync().syncAll()

    assertEquals(true, db.sessionQueries.selectSessionByUuid("m1").executeAsOne().is_finished_on_server)
    assertEquals(emptyList(), db.sessionQueries.selectAwaitingFinish().executeAsList())
  }

  @Test
  fun a_session_still_running_on_the_server_is_not_stored() = runTest {
    auth.start("user-token", PROFILE)
    pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON.unfinished()))

    sync().syncAll()

    assertEquals(null, db.sessionQueries.selectSessionByUuid("m1").executeAsOneOrNull())
  }

  @Test
  fun a_session_without_a_start_is_not_stored() = runTest {
    auth.start("user-token", PROFILE)
    pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON.replace(""""start_time":$START""", """"start_time":null""")))

    sync().syncAll()

    assertEquals(null, db.sessionQueries.selectSessionByUuid("m1").executeAsOneOrNull())
  }

  @Test
  fun a_rename_made_elsewhere_updates_the_stored_session() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON.replace("Commute", "Ride home")))

    sync().syncAll()

    assertEquals("Ride home", db.sessionQueries.selectSessionByUuid("m1").executeAsOne().name)
  }

  /** This phone recorded it and is still uploading: its copy is ahead of the server's. */
  @Test
  fun a_session_this_phone_is_still_uploading_is_left_alone() = runTest {
    auth.start("user-token", PROFILE)
    insertLocalRecording("m1", name = "My walk")
    goneOnServer = setOf("m1")
    pages = listOf(listPage(page = 1, totalPages = 0, total = 0))

    sync().syncAll()
    pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON))
    sync().syncAll()

    val row = db.sessionQueries.selectSessionByUuid("m1").executeAsOne()
    assertEquals("My walk", row.name)
    assertEquals(false, row.is_finished_on_server)
    assertEquals(emptyList(), requests.filter { it.url.encodedPath == "/api/v3/mobile_sessions/m1" })
  }

  @Test
  fun a_session_the_complete_walk_never_saw_and_the_server_404s_is_deleted() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON.withUuid("m2")))
    goneOnServer = setOf("m1")

    sync().syncAll()

    assertEquals(null, db.sessionQueries.selectSessionByUuid("m1").executeAsOneOrNull())
    assertEquals(null, db.measurementStreamQueries.selectStream("m1", PM25).executeAsOneOrNull())
  }

  @Test
  fun a_session_the_walk_skipped_but_the_server_still_has_is_kept() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON.withUuid("m2")))

    sync().syncAll()

    assertEquals("Commute", db.sessionQueries.selectSessionByUuid("m1").executeAsOne().name)
  }

  @Test
  fun a_walk_that_failed_midway_deletes_nothing_and_reports_incomplete() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    pages = listOf(
      listPage(page = 1, totalPages = 2, total = 2, SESSION_JSON.withUuid("m2")),
      listPage(page = 2, totalPages = 2, total = 2, SESSION_JSON.withUuid("m3")),
    )
    failingPage = 2
    goneOnServer = setOf("m1")

    assertEquals(false, sync().syncAll())
    assertEquals("Commute", db.sessionQueries.selectSessionByUuid("m1").executeAsOne().name)
  }

  @Test
  fun signed_out_the_walk_asks_nothing_and_reports_incomplete() = runTest {
    assertEquals(false, sync().syncAll())
    assertEquals(emptyList(), requests)
  }

  @Test
  fun signing_out_deletes_the_sessions_the_server_has_but_not_one_still_uploading() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    insertLocalRecording("local")
    val sync = sync()
    backgroundScope.launch { sync.clearWhenSignedOut() } // never returns; cancelled with the test
    runCurrent()
    assertEquals("Commute", db.sessionQueries.selectSessionByUuid("m1").executeAsOne().name) // signed in: kept

    auth.end()
    runCurrent()

    assertEquals(null, db.sessionQueries.selectSessionByUuid("m1").executeAsOneOrNull())
    assertEquals("My walk", db.sessionQueries.selectSessionByUuid("local").executeAsOne().name)
  }

  @Test
  fun opening_details_of_a_downloaded_session_fetches_each_stream_from_start_to_end_in_12h_windows() = runTest {
    auth.start("user-token", PROFILE)
    val longEnd = START + 20 * HOUR
    pages = listOf(listPage(page = 1, totalPages = 1, total = 1, SESSION_JSON.replace(""""end_time":$END""", """"end_time":$longEnd""")))
    sync().syncAll()
    requests.clear()

    sync().syncMeasurements("m1")

    assertEquals(2, requests.size)
    assertEquals(setOf("/api/v3/mobile_sessions/m1/measurements"), requests.map { it.url.encodedPath }.toSet())
    assertEquals(setOf(PM25), requests.map { it.url.parameters["sensor_name"] }.toSet())
    assertEquals("Bearer user-token", requests.first().headers[HttpHeaders.Authorization])
    assertEquals(START, requests.minOf { it.url.parameters["start_time"]!!.toLong() })
    assertEquals(longEnd, requests.maxOf { it.url.parameters["end_time"]!!.toLong() })
    requests.forEach { assertTrue(it.url.parameters["end_time"]!!.toLong() - it.url.parameters["start_time"]!!.toLong() <= 12 * HOUR) }
  }

  @Test
  fun the_downloaded_readings_keep_their_locations_and_past_shows_their_aggregates() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    measurementsJson = """[{"time":$START,"value":10.0,"latitude":50.0,"longitude":19.0},
      {"time":${START + 1000},"value":20.0,"latitude":50.1,"longitude":19.1}]"""

    sync().syncMeasurements("m1")

    val stream = db.measurementStreamQueries.selectStream("m1", PM25).executeAsOne()
    val track = db.sessionQueries.selectSessionStreamTrack("m1", PM25).executeAsList()
    assertEquals(listOf(50.0 to 19.0, 50.1 to 19.1), track.map { it.latitude to it.longitude })
    assertEquals(Instant.fromEpochMilliseconds(END), stream.synced_until)
    assertEquals(listOf(StreamSummary(PM25, "µg/m³", avg = 15.0, min = 10.0, max = 20.0)), past().single().streams)
  }

  @Test
  fun a_session_opened_before_fetches_nothing() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    sync().syncMeasurements("m1")
    requests.clear()

    sync().syncMeasurements("m1")

    assertEquals(emptyList(), requests)
  }

  @Test
  fun a_failed_download_is_tried_again_on_the_next_open() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    failingMeasurements = true
    sync().syncMeasurements("m1")
    failingMeasurements = false
    requests.clear()

    sync().syncMeasurements("m1")

    assertEquals(1, requests.size)
  }

  /** Recorded and uploaded here: its readings are already local. */
  @Test
  fun a_session_recorded_on_this_phone_fetches_nothing() = runTest {
    auth.start("user-token", PROFILE)
    insertLocalRecording("local")
    db.measurementStreamQueries.insertStreamIfAbsent("local", PM25, "µg/m³", 2)
    val streamId = db.measurementStreamQueries.selectStream("local", PM25).executeAsOne().id
    db.measurementQueries.insertMeasurement(streamId, Instant.fromEpochMilliseconds(START), 5.0, null, null)
    db.sessionQueries.markFinishedOnServer("local")

    sync().syncMeasurements("local")

    assertEquals(emptyList(), requests)
  }

  @Test
  fun a_session_this_phone_is_still_uploading_fetches_nothing() = runTest {
    auth.start("user-token", PROFILE)
    insertLocalRecording("local")
    db.measurementStreamQueries.insertStreamIfAbsent("local", PM25, "µg/m³", 2)

    sync().syncMeasurements("local")

    assertEquals(emptyList(), requests)
  }

  @Test
  fun notes_made_elsewhere_are_stored_on_details_open_at_their_wall_clock_in_the_session_zone() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    notesJson = """[${note(id = 7, text = "Bridge")}]"""

    sync().syncNotes("m1")

    val note = db.noteQueries.selectBySession("m1").executeAsList().single()
    assertEquals("Bridge", note.text)
    assertEquals(Instant.parse("2026-08-14T08:00:00Z"), note.time) // 10:00 in Warsaw
    assertEquals(50.06 to 19.94, note.latitude to note.longitude)
    assertEquals(false, note.has_photo)
    assertEquals(emptyList(), db.noteQueries.selectSessionsWithPending().executeAsList())
  }

  @Test
  fun a_date_sent_with_a_zone_suffix_is_still_read_as_the_wall_clock() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    notesJson = """[${note(id = 7, date = "2026-08-14T10:00:00.000Z")}]"""

    sync().syncNotes("m1")

    assertEquals(Instant.parse("2026-08-14T08:00:00Z"), db.noteQueries.selectBySession("m1").executeAsOne().time)
  }

  @Test
  fun a_note_photo_is_downloaded_with_the_note() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    notesJson = """[${note(id = 7, photo = "https://cdn.example/notes/7.jpg")}]"""

    sync().syncNotes("m1")

    val note = db.noteQueries.selectBySession("m1").executeAsOne()
    assertEquals(PHOTO.toList(), db.noteQueries.selectPhoto(note.id).executeAsOne().photo?.toList())
  }

  @Test
  fun a_failed_photo_download_stores_nothing_so_the_next_open_tries_again() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    notesJson = """[${note(id = 7, photo = "https://cdn.example/notes/7.jpg")}]"""
    failingPhoto = true
    sync().syncNotes("m1")
    assertEquals(emptyList(), db.noteQueries.selectBySession("m1").executeAsList())
    failingPhoto = false

    sync().syncNotes("m1")

    assertEquals(true, db.noteQueries.selectBySession("m1").executeAsOne().has_photo)
  }

  @Test
  fun a_note_edited_elsewhere_is_updated_on_the_next_open() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    notesJson = """[${note(id = 7, text = "Bridge")}]"""
    sync().syncNotes("m1")
    notesJson = """[${note(id = 7, text = "Old bridge")}]"""

    sync().syncNotes("m1")

    assertEquals(listOf("Old bridge"), db.noteQueries.selectBySession("m1").executeAsList().map { it.text })
  }

  @Test
  fun a_note_deleted_elsewhere_is_removed_on_the_next_open() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    notesJson = """[${note(id = 7)}, ${note(id = 8, text = "Park")}]"""
    sync().syncNotes("m1")
    notesJson = """[${note(id = 8, text = "Park")}]"""

    sync().syncNotes("m1")

    assertEquals(listOf("Park"), db.noteQueries.selectBySession("m1").executeAsList().map { it.text })
  }

  /** The outbox sends it later; until then the phone's text wins. */
  @Test
  fun a_note_edited_on_this_phone_and_not_sent_yet_keeps_its_text() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    notesJson = """[${note(id = 7, text = "Bridge")}]"""
    sync().syncNotes("m1")
    val id = db.noteQueries.selectBySession("m1").executeAsOne().id
    db.noteQueries.updateText("Bridge at dusk", id)
    notesJson = """[${note(id = 7, text = "Bridge on the web")}]"""

    sync().syncNotes("m1")

    assertEquals(listOf("Bridge at dusk"), db.noteQueries.selectBySession("m1").executeAsList().map { it.text })
  }

  /** Its POST may be in flight: the server note it creates must not land here as a second copy. */
  @Test
  fun a_session_with_a_note_not_created_on_the_server_yet_is_left_as_it_is() = runTest {
    auth.start("user-token", PROFILE)
    sync().syncAll()
    db.noteQueries.insertNote("m1", Instant.parse("2026-08-14T08:00:00Z"), "Bridge", 50.06, 19.94, null)
    notesJson = """[${note(id = 7, text = "Bridge")}]"""

    sync().syncNotes("m1")

    assertEquals(listOf("Bridge"), db.noteQueries.selectBySession("m1").executeAsList().map { it.text })
  }

  @Test
  fun a_session_this_phone_is_still_uploading_fetches_no_notes() = runTest {
    auth.start("user-token", PROFILE)
    insertLocalRecording("local")

    sync().syncNotes("local")

    assertEquals(emptyList(), requests)
  }

  private suspend fun TestScope.past() =
    LocalPastSessionsRepository(db.sessionQueries, UnconfinedTestDispatcher(testScheduler)).observe().first()

  private fun insertLocalRecording(uuid: String, name: String = "My walk") = db.sessionQueries.insertSession(
    uuid = uuid, type = SessionType.MOBILE, status = SessionStatus.FINISHED, name = name, tags = emptyList(),
    device_id = "aa:bb", device_model = "AirBeamMini", start_time = Instant.fromEpochMilliseconds(START),
    end_time = Instant.fromEpochMilliseconds(END), latitude = null, longitude = null, is_indoor = false,
    is_contributing_to_crowd_map = true, time_zone = "UTC", measurement_interval_millis = 1_000, session_token = null,
  )

  private fun TestScope.sync(): MobileSessionsSync {
    val engine = MockEngine(
      MockEngineConfig().apply {
        dispatcher = UnconfinedTestDispatcher(testScheduler)
        addHandler { request ->
          requests += request
          val path = request.url.encodedPath
          val page = request.url.parameters["page"]?.toInt()
          val uuid = path.removePrefix("/api/v3/mobile_sessions/")
          when {
            request.url.host == "cdn.example" ->
              if (failingPhoto) respondError(HttpStatusCode.InternalServerError) else respond(PHOTO, HttpStatusCode.OK)
            path.endsWith("/notes") -> respond(notesJson, HttpStatusCode.OK, JSON)
            path.endsWith("/measurements") ->
              if (failingMeasurements) respondError(HttpStatusCode.InternalServerError)
              else respond(measurementsJson, HttpStatusCode.OK, JSON)
            page != null && page == failingPage -> respondError(HttpStatusCode.InternalServerError)
            uuid in goneOnServer -> respondError(HttpStatusCode.NotFound)
            page != null -> respond(pages[page - 1], HttpStatusCode.OK, JSON)
            else -> respond(SESSION_JSON.withUuid(uuid), HttpStatusCode.OK, JSON)
          }
        }
      },
    )
    return MobileSessionsSync(
      MobileSessionsApi(createAircastingHttpClient(engine)), auth, db, UnconfinedTestDispatcher(testScheduler),
    )
  }

  private companion object {
    val JSON = headersOf(HttpHeaders.ContentType, "application/json")
    val PROFILE = AccountProfile("u", "u@example.com")
    const val PM25 = "AirBeamMini-PM2.5"
    const val HOUR = 3_600_000L
    const val START = 1786663800000
    const val END = 1786667400000
    const val FINISHED_AT = 1786667460000
    const val SESSION_JSON = """
{"uuid":"m1","title":"Commute","type":"MobileSession","tag_list":"bike work","contribute":true,
  "time_zone":"Europe/Warsaw","start_time":$START,"end_time":$END,"finished_at":$FINISHED_AT,"version":3,
  "latitude":50.06,"longitude":19.94,"share_url":"https://aircasting.org/s/m1",
  "device":{"mac_address":"aa:bb","model":"AirBeamMini","name":null},
  "streams":{
   "AirBeamMini-PM2.5":{"sensor_name":"AirBeamMini-PM2.5","sensor_type_id":2,"measurement_type":"Particulate Matter",
    "unit_symbol":"µg/m³","measurements_count":3600,"average_value":12.5,"threshold_low":9}}}
"""

    val PHOTO = byteArrayOf(1, 2, 3)

    fun note(id: Long, text: String = "Bridge", date: String = "2026-08-14T10:00:00", photo: String? = null) =
      """{"id":$id,"number":0,"text":"$text","date":"$date","latitude":50.06,"longitude":19.94,""" +
        """"photo_location":${photo?.let { "\"$it\"" } ?: "null"}}"""

    fun String.withUuid(uuid: String) = replace(""""uuid":"m1"""", """"uuid":"$uuid"""")

    fun String.unfinished() = replace(""""finished_at":$FINISHED_AT""", """"finished_at":null""")

    fun listPage(page: Int, totalPages: Int, total: Int, vararg sessions: String) =
      """{"meta":{"total":$total,"page":$page,"per_page":500,"total_pages":$totalPages},"sessions":[""" +
        sessions.joinToString(",") + "]}"
  }
}
