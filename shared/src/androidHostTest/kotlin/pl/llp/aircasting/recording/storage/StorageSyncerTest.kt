package pl.llp.aircasting.recording.storage

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.FakeAirBeamLink
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.storage.DownloadFailure
import pl.llp.aircasting.bluetooth.storage.StorageEvent
import pl.llp.aircasting.bluetooth.storage.StorageStep
import pl.llp.aircasting.bluetooth.storage.StoredRecord
import pl.llp.aircasting.bluetooth.storage.V2SyncEstimate
import pl.llp.aircasting.bluetooth.v2_firmware_specific.DeviceReportedState
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.local.LocalFixedUploadQueue
import pl.llp.aircasting.data.local.LocalMeasurementRepository
import pl.llp.aircasting.data.local.LocalMeasurementStreamRepository
import pl.llp.aircasting.data.local.LocalSessionRepository
import pl.llp.aircasting.data.local.testDatabase
import pl.llp.aircasting.data.network.FixedSessionsApi
import pl.llp.aircasting.data.network.createAircastingHttpClient
import pl.llp.aircasting.data.network.upload.FixedStorageUploader
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.recording.BackgroundSessionHost
import pl.llp.aircasting.recording.KeepAwake
import pl.llp.aircasting.recording.PhoneLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid
import pl.llp.aircasting.domain.session.FixedReading

class StorageSyncerTest {
  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries)
  private val streams = LocalMeasurementStreamRepository(db.measurementStreamQueries)
  private val measurements = LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries)
  private val queue = LocalFixedUploadQueue(db.fixedUploadQueueQueries)
  private val link = FakeAirBeamLink()
  private val awake = CountingKeepAwake()
  private val posts = mutableListOf<String>()
  private var onAccount: Boolean? = false

  private val mobileUuid = "aaaa0000-1111-2222-3333-444455556666"
  private val fixedUuid = "ffff0000-1111-2222-3333-444455556666"
  private val pm25 = "AirBeam3-PM2.5"
  private val wallClock = LocalDateTime(2023, 1, 6, 11, 19, 37)

  private fun syncer(recording: Boolean = false, upload: HttpStatusCode = HttpStatusCode.OK): StorageSyncer {
    val engine = MockEngine { request ->
      when {
        request.method == HttpMethod.Get ->
          respond(sessionJson(request.url.encodedPath.substringAfterLast('/')), HttpStatusCode.OK, JSON)
        upload != HttpStatusCode.OK -> respondError(upload)
        else -> respond("").also { posts += request.url.encodedPath }
      }
    }
    val auth = StoredAuthSession(MapSettings()).apply { start("tok", AccountProfile("u", "u@example.com")) }
    return StorageSyncer(
      link, flowOf(recording), sessions, streams, measurements, WarsawPhone, queue,
      FixedStorageUploader(FixedSessionsApi(createAircastingHttpClient(engine)), queue, auth),
      awake, NoHost, SavedSessionCheck(link, sessions) { onAccount },
    )
  }

  private fun connect(device: AirBeamDevice) {
    link.state.value = LinkState.Connected(DiscoveredAirBeam(DeviceId("id"), "AirBeam", device))
  }

  private suspend fun seed(uuid: String, type: SessionType, status: SessionStatus) {
    sessions.insert(
      Session(
        uuid = uuid, type = type, status = status, name = "s", tags = emptyList(),
        startTime = Instant.parse("2023-01-01T00:00:00Z"), timeZone = "Europe/Warsaw", measurementInterval = 1.seconds,
      )
    )
    streams.findOrCreate(uuid, pm25, "µg/m³", sensorTypeId = 3)
  }

  private fun record(uuid: String) =
    StoredRecord(uuid, wallClock, GeoLocation(50.0, 19.9), listOf(SensorReading(pm25, "µg/m³", 7.0, null)))

  private suspend fun storedMobile() =
    measurements.observeRecent(streams.findBySession(mobileUuid).single().id, limit = 10).first()

  @Test
  fun an_airbeam3_sync_imports_mobile_uploads_fixed_clears_and_disconnects() = runTest {
    seed(mobileUuid, SessionType.MOBILE, SessionStatus.DISCONNECTED)
    connect(AirBeamDevice.AirBeam3)
    link.storage = listOf(
      StorageEvent.StepStarted(StorageStep.Mobile, 1),
      StorageEvent.Record(StorageStep.Mobile, record(mobileUuid)),
      StorageEvent.StepStarted(StorageStep.FixedWifi, 1),
      StorageEvent.Record(StorageStep.FixedWifi, record(fixedUuid)),
      StorageEvent.Finished,
    )
    val syncer = syncer()

    syncer.sync()

    assertEquals(SyncState.Done(SyncOutcome.Cleared, unplug = true), syncer.state.value)
    assertEquals(1, storedMobile().size)
    assertEquals(SessionStatus.DISCONNECTED, sessions.find(mobileUuid)!!.status)
    assertEquals(listOf("/api/v3/fixed_sessions/$fixedUuid/measurements"), posts)
    assertEquals(1, link.clears)
    assertEquals(1, link.disconnects)
    assertEquals(listOf("acquire", "release"), awake.calls)
  }

  @Test
  fun too_many_corrupt_lines_keep_the_storage() = runTest {
    connect(AirBeamDevice.AirBeam3)
    link.storage = listOf(
      StorageEvent.StepStarted(StorageStep.Mobile, 1),
      StorageEvent.Corrupt(StorageStep.Mobile, "garbage"),
      StorageEvent.Finished,
    )
    val syncer = syncer()

    syncer.sync()

    assertEquals(SyncState.Done(SyncOutcome.KeptCorrupted, unplug = true), syncer.state.value)
    assertEquals(0, link.clears)
  }

  @Test
  fun a_failed_fixed_upload_keeps_the_storage_and_the_queue() = runTest {
    connect(AirBeamDevice.AirBeam3)
    link.storage = listOf(StorageEvent.Record(StorageStep.FixedWifi, record(fixedUuid)), StorageEvent.Finished)
    val syncer = syncer(upload = HttpStatusCode.ServiceUnavailable)

    syncer.sync()

    assertEquals(SyncState.Done(SyncOutcome.UploadPending, unplug = true), syncer.state.value)
    assertEquals(0, link.clears)
    assertEquals(1L, queue.count(fixedUuid))
  }

  @Test
  fun a_failed_download_clears_nothing_and_still_disconnects() = runTest {
    connect(AirBeamDevice.AirBeam3)
    link.storage = listOf(StorageEvent.Failed(DownloadFailure.LinkLost))
    val syncer = syncer()

    syncer.sync()

    assertEquals(SyncState.Failed(SyncFailure.Download(DownloadFailure.LinkLost)), syncer.state.value)
    assertEquals(0, link.clears)
    assertEquals(1, link.disconnects)
    assertEquals(listOf("acquire", "release"), awake.calls)
  }

  @Test
  fun sync_is_refused_while_a_session_records() = runTest {
    connect(AirBeamDevice.AirBeam3)
    val syncer = syncer(recording = true)

    syncer.sync()

    assertEquals(SyncState.Failed(SyncFailure.SessionRecording), syncer.state.value)
    assertEquals(0, link.downloads)
    assertTrue(awake.calls.isEmpty())
  }

  @Test
  fun mini_v2_readings_go_to_the_saved_session_by_its_type() = runTest {
    seed(fixedUuid, SessionType.FIXED, SessionStatus.RECORDING)
    connect(AirBeamDevice.Mini.V2)
    link.deviceState = DeviceReportedState.HasSavedSession(Uuid.parse(fixedUuid), fileSizeBytes = 13)
    val at = Instant.fromEpochSeconds(1_700_000_000)
    link.storage = listOf(
      StorageEvent.SizeReported(13),
      StorageEvent.Readings(listOf(SensorReading(pm25, "µg/m³", 9.0, at)), records = 1),
      StorageEvent.Finished,
    )
    val syncer = syncer()

    syncer.sync()

    assertEquals(SyncState.Done(SyncOutcome.Cleared, unplug = false), syncer.state.value)
    assertEquals(listOf("/api/v3/fixed_sessions/$fixedUuid/measurements"), posts)
  }

  @Test
  fun the_mini_v2_estimate_uses_the_saved_sessions_type() = runTest {
    seed(mobileUuid, SessionType.MOBILE, SessionStatus.DISCONNECTED)
    connect(AirBeamDevice.Mini.V2)
    link.deviceState = DeviceReportedState.HasSavedSession(Uuid.parse(mobileUuid), fileSizeBytes = 120_000)

    assertEquals(V2SyncEstimate.duration(120_000, mobileUnderOneMinute = true), syncer().estimate())
  }

  @Test
  fun a_saved_session_not_on_the_account_is_discarded_and_not_downloaded() = runTest {
    seed(mobileUuid, SessionType.MOBILE, SessionStatus.DISCONNECTED)
    connect(AirBeamDevice.Mini.V2)
    link.deviceState = DeviceReportedState.HasSavedSession(Uuid.random(), fileSizeBytes = 1_000_000)
    val syncer = syncer()

    assertEquals(Duration.ZERO, syncer.estimate())
    syncer.sync(finishing = mobileUuid)

    assertEquals(SyncState.Done(SyncOutcome.Discarded, unplug = false), syncer.state.value)
    assertEquals(1, link.discards)
    assertEquals(0, link.downloads)
    assertEquals(SessionStatus.DISCONNECTED, sessions.find(mobileUuid)!!.status)
    assertEquals(1, link.disconnects)
  }

  /** Downloading it would lose it: readings of an unknown session are dropped, then the V2 wipes itself. */
  @Test
  fun a_saved_session_that_is_not_on_this_phone_stays_on_the_device() = runTest {
    onAccount = null
    connect(AirBeamDevice.Mini.V2)
    link.deviceState = DeviceReportedState.HasSavedSession(Uuid.random(), fileSizeBytes = 100)
    val syncer = syncer()

    syncer.sync()

    assertEquals(SyncState.Failed(SyncFailure.NotOnPhone), syncer.state.value)
    assertEquals(0, link.discards)
    assertEquals(0, link.downloads)
  }

  /** Active "Finish & sync now" (legacy SessionFinisher): ends at the last reading, not at sync time. */
  @Test
  fun finish_and_sync_finishes_that_session_at_its_last_imported_reading() = runTest {
    seed(mobileUuid, SessionType.MOBILE, SessionStatus.DISCONNECTED)
    connect(AirBeamDevice.AirBeam3)
    link.storage = listOf(
      StorageEvent.StepStarted(StorageStep.Mobile, 1),
      StorageEvent.Record(StorageStep.Mobile, record(mobileUuid)),
      StorageEvent.Finished,
    )

    syncer().sync(finishing = mobileUuid)

    val session = sessions.find(mobileUuid)!!
    assertEquals(SessionStatus.FINISHED, session.status)
    assertEquals(Instant.parse("2023-01-06T10:19:37Z"), session.endTime) // wallClock read in Warsaw, UTC+1
  }

  /** Storage is kept for a retry, and a retry imports only into DISCONNECTED sessions. */
  @Test
  fun corrupt_storage_does_not_finish_the_session() = runTest {
    seed(mobileUuid, SessionType.MOBILE, SessionStatus.DISCONNECTED)
    connect(AirBeamDevice.AirBeam3)
    link.storage = listOf(
      StorageEvent.StepStarted(StorageStep.Mobile, 1),
      StorageEvent.Corrupt(StorageStep.Mobile, "garbage"),
      StorageEvent.Finished,
    )

    syncer().sync(finishing = mobileUuid)

    assertEquals(SessionStatus.DISCONNECTED, sessions.find(mobileUuid)!!.status)
  }

  @Test
  fun a_finished_mobile_session_is_discarded_and_not_downloaded() = runTest {
    seed(mobileUuid, SessionType.MOBILE, SessionStatus.FINISHED)
    connect(AirBeamDevice.Mini.V2)
    link.deviceState = DeviceReportedState.HasSavedSession(Uuid.parse(mobileUuid), fileSizeBytes = 13)
    val syncer = syncer()

    syncer.sync()

    assertEquals(SyncState.Done(SyncOutcome.Discarded, unplug = false), syncer.state.value)
    assertEquals(1, link.discards)
    assertEquals(0, link.downloads)
  }

  /** Its stream has no sensor_type_id on the server, so it would stay queued forever. */
  @Test
  fun a_session_stuck_since_an_earlier_sync_does_not_hold_the_clear_back() = runTest {
    val stuck = "0000aaaa-1111-2222-3333-444455556666"
    queue.enqueue(listOf(FixedReading(stuck, "Unknown-X", Instant.fromEpochSeconds(1_600_000_000), 1.0)))
    connect(AirBeamDevice.AirBeam3)
    link.storage = listOf(StorageEvent.Record(StorageStep.FixedWifi, record(fixedUuid)), StorageEvent.Finished)
    val syncer = syncer()

    syncer.sync()

    assertEquals(SyncState.Done(SyncOutcome.Cleared, unplug = true), syncer.state.value)
    assertEquals(1, link.clears)
    assertEquals(1L, queue.count(stuck))
  }

  private fun sessionJson(uuid: String) = """
    {"uuid":"$uuid","title":"t","time_zone":"Europe/Warsaw","streams":{
      "$pm25":{"sensor_name":"$pm25","unit_symbol":"µg/m³","sensor_type_id":3}}}
  """.trimIndent()

  private companion object {
    val JSON = headersOf(HttpHeaders.ContentType, "application/json")
  }
}

private class CountingKeepAwake : KeepAwake {
  val calls = mutableListOf<String>()
  override fun acquire() { calls += "acquire" }
  override fun release() { calls += "release" }
}

private object NoHost : BackgroundSessionHost {
  override fun start() = Unit
  override fun stop() = Unit
}

private object WarsawPhone : PhoneLocation {
  override fun latest() = GeoLocation(52.23, 21.01)
  override suspend fun track() = Unit
  override suspend fun awaitFix() = error("unused")
}
