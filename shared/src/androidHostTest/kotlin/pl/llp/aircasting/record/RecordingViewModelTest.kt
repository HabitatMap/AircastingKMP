package pl.llp.aircasting.record

import androidx.lifecycle.ViewModelStore
import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.ConfigResult
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.FailureReason
import pl.llp.aircasting.bluetooth.FakeAirBeamLink
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.bluetooth.SessionConfig
import pl.llp.aircasting.bluetooth.hardwareId
import pl.llp.aircasting.bluetooth.storage.DownloadFailure
import pl.llp.aircasting.bluetooth.storage.StorageEvent
import pl.llp.aircasting.bluetooth.v2_firmware_specific.DeviceReportedState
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

import pl.llp.aircasting.recording.BackgroundSessionHost
import pl.llp.aircasting.recording.FixedSessionStarter
import pl.llp.aircasting.recording.KeepAwake
import pl.llp.aircasting.recording.MicrophoneRecorder
import pl.llp.aircasting.recording.NewFixedSession
import pl.llp.aircasting.recording.PhoneLocation
import pl.llp.aircasting.recording.Placement
import pl.llp.aircasting.recording.RecordingEngine
import pl.llp.aircasting.recording.RegisteredFixedSession
import pl.llp.aircasting.recording.WifiCredentials
import pl.llp.aircasting.recording.storage.SavedSessionCheck
import pl.llp.aircasting.recording.storage.StorageSyncer
import pl.llp.aircasting.settings.mic.MicrophoneLevelSource
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

class RecordingViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries, Dispatchers.Unconfined)
  private val link = FakeAirBeamLink()
  private val krakow = GeoLocation(50.06, 19.94)
  private val location = FakePhoneLocation(krakow)
  private val engine = RecordingEngine(
    link,
    sessions,
    LocalMeasurementStreamRepository(db.measurementStreamQueries, Dispatchers.Unconfined),
    LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries, Dispatchers.Unconfined),
    location,
    NoHost,
    Clock.System,
    TimeZone.UTC,
  )
  // Lazy: built after `setMain`, or `viewModelScope` binds to the real Main and never runs.
  private val registered = mutableListOf<NewFixedSession>()
  private var registration: RegisteredFixedSession? =
    RegisteredFixedSession(
      "0123456789abcdef0123456789abcdef",
      mapOf("AirBeam-PM1" to 1, "AirBeam-PM2.5" to 2),
      userToken = "user-token",
    )
  private val fixedStarter = FixedSessionStarter(link, zoneOffsetHours = { 0 }, register = { session ->
    registered += session
    registration
  })
  private val miniV2 = DiscoveredAirBeam(DeviceId("AA:BB:CC:DD:EE:FF"), "AirBeamMini-1234", AirBeamDevice.Mini.V2)
  private val otherMini = DiscoveredAirBeam(DeviceId("11:22:33:44:55:66"), "AirBeamMini-9999", AirBeamDevice.Mini.V2)
  private val form = NewSessionForm(
    method = RecordingMethod.AirBeamMobile,
    name = "Morning walk",
    committedTags = listOf("bike", "commute"),
    device = miniV2,
  )

  private val mic = MicrophoneRecorder(
    levels = object : MicrophoneLevelSource {
      override fun levels() = emptyFlow<Double>()
    },
    calibrationOffset = { 100 },
    sessions = sessions,
    streams = LocalMeasurementStreamRepository(db.measurementStreamQueries, Dispatchers.Unconfined),
    measurements = LocalMeasurementRepository(
      db.measurementQueries,
      db.pendingUploadQueries,
      Dispatchers.Unconfined
    ),
    location = location,
    host = NoHost,
    clock = Clock.System,
    timeZone = TimeZone.UTC,
  )
  private val micForm = NewSessionForm(method = RecordingMethod.PhoneMicrophone, name = "Street noise")

  @Test
  fun start_records_a_phone_microphone_session_without_any_airbeam() = runTest {
    vm.start(micForm)
    runCurrent()

    assertEquals(StartState.Started, vm.startState.value)
    assertEquals(emptyList(), link.connects)
    assertEquals("Builtin", sessions.observeAll().first().single().deviceId)
  }

  @Test
  fun a_second_microphone_session_is_refused() = runTest {
    vm.start(micForm)
    runCurrent()
    vm.start(micForm)
    runCurrent()

    assertEquals(StartState.MicBusy, vm.startState.value)
  }

  @Test
  fun start_records_the_form_on_the_connected_airbeam() = runTest {
    link.state.value = LinkState.Connected(miniV2)

    vm.start(form)
    runCurrent()

    assertEquals(StartState.Started, vm.startState.value)
    val session = sessions.find(link.configured.single().uuid.toString())
    assertEquals("Morning walk", session?.name)
    assertEquals(listOf("bike", "commute"), session?.tags)
  }

  @Test
  fun start_connects_the_picked_airbeam_and_records_on_it() = runTest {
    vm.start(form)
    runCurrent()

    assertEquals(listOf(miniV2), link.connects)
    assertEquals(StartState.Started, vm.startState.value)
    assertEquals(miniV2.hardwareId, sessions.find(link.configured.single().uuid.toString())?.deviceId)
  }

  /** Connecting again would tear down a working link and redo the handshake for nothing. */
  @Test
  fun start_reuses_a_link_already_on_the_picked_airbeam() = runTest {
    link.state.value = LinkState.Connected(miniV2)

    vm.start(form)
    runCurrent()

    assertEquals(emptyList(), link.connects)
    assertEquals(StartState.Started, vm.startState.value)
  }

  @Test
  fun start_switches_to_the_picked_airbeam_when_linked_to_another() = runTest {
    link.state.value = LinkState.Connected(otherMini)

    vm.start(form)
    runCurrent()

    assertEquals(listOf(miniV2), link.connects)
    assertEquals(miniV2.hardwareId, sessions.find(link.configured.single().uuid.toString())?.deviceId)
  }

  @Test
  fun a_failed_connect_fails_without_configuring() = runTest {
    link.connectFailure = FailureReason.NoDeviceFound

    vm.start(form)
    runCurrent()

    assertEquals(StartState.Failed(ConfigResult.NotConnected), vm.startState.value)
    assertEquals(emptyList(), link.configured)
  }

  /** The wizard can't get here without a pick, but the VM mustn't fall back to whatever is linked. */
  @Test
  fun start_without_a_picked_airbeam_fails_without_connecting() = runTest {
    link.state.value = LinkState.Connected(miniV2)

    vm.start(form.copy(device = null))
    runCurrent()

    assertEquals(StartState.Failed(ConfigResult.NotConnected), vm.startState.value)
    assertEquals(emptyList(), link.connects)
    assertEquals(emptyList(), link.configured)
  }

  /** The confirm screen stays put with the form intact, so the user can retry. */
  @Test
  fun a_rejected_configure_is_reported_as_is() = runTest {
    link.state.value = LinkState.Connected(miniV2)
    link.configureResult = ConfigResult.NotSyncedFailure

    vm.start(form)
    runCurrent()

    assertEquals(StartState.Failed(ConfigResult.NotSyncedFailure), vm.startState.value)
  }

  /** The device must not stream before the phone has a fix, or its first readings land in New York. */
  @Test
  fun start_waits_for_a_fix_before_configuring() = runTest {
    location.live.value = null
    link.state.value = LinkState.Connected(miniV2)

    vm.start(form)
    runCurrent()
    assertEquals(StartState.Preparing(PrepareStep.Locating), vm.startState.value)
    assertEquals(emptyList(), link.configured)

    location.live.value = krakow
    runCurrent()

    assertEquals(StartState.Started, vm.startState.value)
    assertEquals(krakow, (link.configured.single() as SessionConfig.Mobile).location)
  }

  /** Indoors there may be no fix at all; recording without one beats never recording. */
  @Test
  fun start_stops_waiting_for_a_fix_after_the_timeout() = runTest {
    location.live.value = null
    link.state.value = LinkState.Connected(miniV2)

    vm.start(form)
    advanceTimeBy(LocatingTimeout - 1.milliseconds)
    runCurrent()
    assertEquals(StartState.Preparing(PrepareStep.Locating), vm.startState.value)

    advanceTimeBy(2.milliseconds)
    runCurrent()
    assertEquals(StartState.Started, vm.startState.value)
  }

  @Test
  fun a_second_tap_while_preparing_starts_nothing_more() = runTest {
    location.live.value = null
    link.state.value = LinkState.Connected(miniV2)

    vm.start(form)
    runCurrent()
    vm.start(form)
    location.live.value = krakow
    runCurrent()

    assertEquals(1, link.configured.size)
  }

  @Test
  fun stop_finishes_the_session() = runTest {
    link.state.value = LinkState.Connected(miniV2)
    vm.start(form)
    runCurrent()

    vm.stop()
    runCurrent()

    assertNotNull(sessions.find(link.configured.single().uuid.toString())?.endTime)
    assertTrue(!engine.recording.first())
  }
  /** The mic records through MicrophoneRecorder; it must never configure the AirBeam on the link. */
  @Test
  fun a_microphone_session_leaves_the_connected_airbeam_alone() = runTest {
    link.state.value = LinkState.Connected(miniV2)

    vm.start(form.copy(method = RecordingMethod.PhoneMicrophone))
    runCurrent()

    assertEquals(StartState.Started, vm.startState.value)
    assertEquals(emptyList(), link.configured)
  }
  private val fixedForm = form.copy(method = RecordingMethod.AirBeamFixed, wifi = WifiCredentials(
    "HomeNet",
    "secret"
  )
  )

  /** Its place comes from the form, so a missing GPS fix must not hold it up. */
  @Test
  fun fixed_start_configures_the_airbeam_without_waiting_for_a_fix() = runTest {
    location.live.value = null

    vm.start(fixedForm)
    runCurrent()

    assertEquals(StartState.Started, vm.startState.value)
    assertEquals(Placement.Indoor, registered.single().placement)
    assertEquals("HomeNet", (link.configured.single() as SessionConfig.FixedWiFi).ssid)
    assertEquals(1, link.disconnects)
  }

  @Test
  fun fixed_start_never_records_a_local_session() = runTest {
    vm.start(fixedForm)
    runCurrent()

    assertEquals(null, sessions.find(link.configured.single().uuid.toString()))
    assertTrue(!engine.recording.first())
  }

  @Test
  fun fixed_start_signed_out_says_so_and_leaves_the_airbeam_alone() = runTest {
    registration = null

    vm.start(fixedForm)
    runCurrent()

    assertEquals(StartState.SignedOut, vm.startState.value)
    assertEquals(emptyList(), link.configured)
  }

  /** The confirm screen stays put, so the user can fix the password and retry. */
  @Test
  fun fixed_start_reports_a_device_failure_as_is() = runTest {
    link.configureResult = ConfigResult.WifiPassFailure

    vm.start(fixedForm)
    runCurrent()

    assertEquals(StartState.Failed(ConfigResult.WifiPassFailure), vm.startState.value)
  }

  /** The wizard can't get here without a pin, but the VM mustn't register an outdoor session nowhere. */
  @Test
  fun fixed_outdoor_without_a_pin_fails_without_touching_anything() = runTest {
    vm.start(fixedForm.copy(indoor = false))
    runCurrent()

    assertEquals(StartState.Failed(ConfigResult.BadConfigFailure), vm.startState.value)
    assertEquals(emptyList(), link.connects)
    assertTrue(registered.isEmpty())
  }
  /** Back from Confirm: an old failure mustn't greet the user after they've fixed the details. */
  @Test
  fun leaving_confirm_forgets_a_failed_start() = runTest {
    link.configureResult = ConfigResult.WifiPassFailure
    vm.start(fixedForm)
    runCurrent()

    vm.clearFailure()

    assertEquals(StartState.Idle, vm.startState.value)
  }

  /** A Mini V2 start can take 30 s; stepping back mustn't make the app forget it's still going. */
  @Test
  fun leaving_confirm_mid_start_keeps_the_start_going() = runTest {
    vm.start(fixedForm) // Preparing is set synchronously; the launched work hasn't run yet

    vm.clearFailure()

    assertEquals(StartState.Preparing(PrepareStep.Configuring), vm.startState.value)
  }
  // Unconfined: the fake's disconnect doesn't suspend, so onCleared's launch runs at once.
  private var onAccount: Boolean? = false
  private val savedSessions = SavedSessionCheck(link, sessions) { onAccount }
  private val queue = LocalFixedUploadQueue(db.fixedUploadQueueQueries, Dispatchers.Unconfined)
  private val syncer = StorageSyncer(
    link, engine.recording, sessions,
    LocalMeasurementStreamRepository(db.measurementStreamQueries, Dispatchers.Unconfined),
    LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries, Dispatchers.Unconfined),
    location, queue,
    FixedStorageUploader(
      FixedSessionsApi(createAircastingHttpClient(MockEngine { error("no network") })), queue, StoredAuthSession(MapSettings()),
    ),
    object : KeepAwake {
      override fun acquire() = Unit
      override fun release() = Unit
    },
    NoHost, savedSessions,
  )
  private val saved = Uuid.random()

  private fun linkedWithSavedSession(hasMeasurements: Boolean = true) {
    link.state.value = LinkState.Connected(miniV2)
    link.deviceState = DeviceReportedState.HasSavedSession(saved, fileSizeBytes = 100, hasMeasurements)
  }

  @Test
  fun a_saved_session_on_the_account_asks_before_starting() = runTest {
    sessions.insert(savedSession(saved))
    linkedWithSavedSession()

    vm.start(form)
    runCurrent()

    assertEquals(StartState.SavedSessionFound(canSync = true), vm.startState.value)
    assertEquals(0, link.discards)
    assertEquals(emptyList(), link.configured)
  }

  @Test
  fun a_saved_session_not_on_the_account_is_discarded_and_the_new_one_starts() = runTest {
    linkedWithSavedSession()

    vm.start(form)
    runCurrent()

    assertEquals(1, link.discards)
    assertEquals(StartState.Started, vm.startState.value)
  }

  @Test
  fun a_saved_session_that_is_not_on_this_phone_asks_without_offering_a_sync() = runTest {
    onAccount = null
    linkedWithSavedSession()

    vm.start(form)
    runCurrent()

    assertEquals(StartState.SavedSessionFound(canSync = false), vm.startState.value)
    assertEquals(0, link.discards)
  }

  /** Legacy asks only when there are measurements to lose. */
  @Test
  fun an_empty_saved_session_is_discarded_without_asking() = runTest {
    sessions.insert(savedSession(saved))
    linkedWithSavedSession(hasMeasurements = false)

    vm.start(form)
    runCurrent()

    assertEquals(1, link.discards)
    assertEquals(StartState.Started, vm.startState.value)
  }

  @Test
  fun choosing_to_discard_wipes_the_saved_session_then_starts() = runTest {
    sessions.insert(savedSession(saved))
    linkedWithSavedSession()

    vm.start(form, OnSavedSession.Discard)
    runCurrent()

    assertEquals(1, link.discards)
    assertEquals(0, link.downloads)
    assertEquals(StartState.Started, vm.startState.value)
  }

  /** The syncer always disconnects at the end, so Start connects again before configuring. */
  @Test
  fun choosing_to_sync_downloads_reconnects_then_starts() = runTest {
    sessions.insert(savedSession(saved))
    linkedWithSavedSession()

    vm.start(form, OnSavedSession.Sync)
    runCurrent()

    assertEquals(1, link.downloads)
    assertEquals(0, link.discards)
    assertEquals(listOf(miniV2), link.connects)
    assertEquals(StartState.Started, vm.startState.value)
  }

  @Test
  fun a_failed_sync_starts_nothing_and_keeps_the_data() = runTest {
    sessions.insert(savedSession(saved))
    linkedWithSavedSession()
    link.storage = listOf(StorageEvent.Failed(DownloadFailure.Timeout))

    vm.start(form, OnSavedSession.Sync)
    runCurrent()

    assertEquals(StartState.SyncFailed, vm.startState.value)
    assertEquals(0, link.discards)
    assertEquals(emptyList(), link.configured)
  }

  /** Before the backend call: cancelling the dialog must not leave an empty session on the server. */
  @Test
  fun a_fixed_start_asks_before_registering_the_session() = runTest {
    sessions.insert(savedSession(saved))
    linkedWithSavedSession()

    vm.start(form.copy(method = RecordingMethod.AirBeamFixed))
    runCurrent()

    assertEquals(StartState.SavedSessionFound(canSync = true), vm.startState.value)
    assertEquals(emptyList(), registered)
  }

  private val vm by lazy {
    RecordingViewModel(link, engine, location, fixedStarter, mic, syncer, savedSessions, appScope = CoroutineScope(Dispatchers.Unconfined))
  }

  /** What the navigation entry does when the wizard leaves the back stack. */
  private fun RecordingViewModel.leaveWizard() =
    ViewModelStore().apply { put("wizard", this@leaveWizard) }.clear()

  @Test
  fun connect_links_the_picked_airbeam_before_start() = runTest {
    vm.connect(miniV2)
    runCurrent()

    assertEquals(listOf(miniV2), link.connects)
    assertEquals(LinkState.Connected(miniV2), link.state.value)
  }

  /** A quick Start must join the attempt that Next began, not tear it down and redo the handshake. */
  @Test
  fun start_joins_the_wizard_connect_instead_of_restarting_it() = runTest {
    val pending = CompletableDeferred<Unit>()
    link.pendingConnect = pending
    vm.connect(miniV2)
    runCurrent()

    vm.start(form)
    runCurrent()
    pending.complete(Unit)
    runCurrent()

    assertEquals(listOf(miniV2), link.connects)
    assertEquals(StartState.Started, vm.startState.value)
  }

  @Test
  fun leaving_the_wizard_drops_the_link_it_opened() = runTest {
    vm.connect(miniV2)
    runCurrent()

    vm.leaveWizard()

    assertEquals(1, link.disconnects)
  }

  @Test
  fun leaving_after_a_mobile_start_keeps_recording_over_the_link() = runTest {
    vm.connect(miniV2)
    runCurrent()
    vm.start(form)
    runCurrent()

    vm.leaveWizard()

    assertEquals(0, link.disconnects)
  }

  /** Opening and cancelling the wizard mid-session must not cut the running session's AirBeam. */
  @Test
  fun leaving_without_connecting_leaves_an_existing_link_alone() = runTest {
    link.state.value = LinkState.Connected(otherMini)

    vm.leaveWizard()

    assertEquals(0, link.disconnects)
  }

  @Test
  fun fixed_start_over_cellular_configures_cellular() = runTest {
    val ab3 = DiscoveredAirBeam(DeviceId("00:11:22:33:44:55"), "AirBeam3:246f28c47698", AirBeamDevice.AirBeam3)

    vm.start(fixedForm.copy(device = ab3, cellular = true))
    runCurrent()

    assertEquals(StartState.Started, vm.startState.value)
    assertIs<SessionConfig.FixedCellular>(link.configured.single())
  }
  /** Wrong password, Start again: the backend must still hold one session, now configured. */
  @Test
  fun a_fixed_retry_reuses_the_session_already_on_the_backend() = runTest {
    link.configureResult = ConfigResult.WifiPassFailure
    vm.start(fixedForm)
    runCurrent()
    link.configureResult = ConfigResult.Success

    vm.start(fixedForm.copy(wifi = WifiCredentials("HomeNet", "right")))
    runCurrent()

    assertEquals(StartState.Started, vm.startState.value)
    assertEquals(1, registered.size)
    assertEquals(registered.single().uuid, link.configured.last().uuid)
  }

  @Test
  fun a_fixed_device_failure_marks_the_session_registered() = runTest {
    assertFalse(vm.sessionRegistered.value)
    link.configureResult = ConfigResult.WifiPassFailure

    vm.start(fixedForm)
    runCurrent()

    assertTrue(vm.sessionRegistered.value)
  }

  /** Nothing reached the backend, so the form stays free and the next Start registers. */
  @Test
  fun a_signed_out_fixed_start_registers_nothing() = runTest {
    registration = null

    vm.start(fixedForm)
    runCurrent()

    assertFalse(vm.sessionRegistered.value)
  }
}

/** [live] stands for the running GPS session's fix; null until it has one. */
private class FakePhoneLocation(fix: GeoLocation?) : PhoneLocation {
  val live = MutableStateFlow(fix)

  override fun latest() = live.value

  override suspend fun track() = awaitCancellation()

  override suspend fun awaitFix() = live.filterNotNull().first()
}

private object NoHost : BackgroundSessionHost {
  override fun start() {}
  override fun stop() {}
}
