package pl.llp.aircasting.record

import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.BluetoothRadio
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.FakeAirBeamLink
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
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.recording.BackgroundSessionHost
import pl.llp.aircasting.recording.KeepAwake
import pl.llp.aircasting.recording.PhoneLocation
import pl.llp.aircasting.recording.storage.SavedSessionCheck
import pl.llp.aircasting.recording.storage.StorageSyncer
import pl.llp.aircasting.recording.storage.SyncState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import pl.llp.aircasting.bluetooth.FailureReason

@OptIn(ExperimentalCoroutinesApi::class)
class StorageSyncViewModelTest {
  private val link = FakeAirBeamLink()
  private val recording = MutableStateFlow(false)
  private val radio = SwitchableRadio()
  private val mini = DiscoveredAirBeam(DeviceId("id-mini"), "AirBeamMini-1234", AirBeamDevice.Mini.V2)

  @BeforeTest
  fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries)

  private fun viewModel(): StorageSyncViewModel {
    val queue = LocalFixedUploadQueue(db.fixedUploadQueueQueries)
    val syncer = StorageSyncer(
      link, recording, sessions, LocalMeasurementStreamRepository(db.measurementStreamQueries),
      LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries), NowhereSpecial, queue,
      FixedStorageUploader(FixedSessionsApi(createAircastingHttpClient(MockEngine { error("no network") })), queue, StoredAuthSession(MapSettings())),
      NoKeepAwake, NoSyncHost, SavedSessionCheck(link, sessions) { false },
    )
    return StorageSyncViewModel(link, syncer, recording, radio)
  }

  private fun StorageSyncViewModel.connectTo(device: DiscoveredAirBeam) {
    next() // power on -> device
    selectDevice(device)
    next() // -> connect
  }

  @Test
  fun a_recording_session_stops_the_wizard_before_any_connect() = runTest {
    recording.value = true
    val vm = viewModel()

    assertEquals(SyncStep.Busy, vm.state.value.step)
    vm.connectTo(mini)
    assertTrue(link.connects.isEmpty())
  }

  @Test
  fun a_long_mini_v2_sync_asks_first() = runTest {
    val saved = Uuid.random()
    sessions.insert(savedSession(saved))
    val vm = viewModel()
    vm.connectTo(mini)
    assertEquals(ConnectState.Connected, vm.state.value.connect)
    link.deviceState = DeviceReportedState.HasSavedSession(saved, fileSizeBytes = 1_000_000)

    vm.next()

    // estimate() reads the DB on the IO dispatcher: wait for the step to move on.
    assertEquals(SyncStep.Confirm, vm.state.first { it.step != SyncStep.Connect }.step)
    assertEquals(0, link.downloads)
  }

  @Test
  fun a_short_sync_starts_right_after_connecting() = runTest {
    val saved = Uuid.random()
    sessions.insert(savedSession(saved))
    val vm = viewModel()
    vm.connectTo(mini)
    link.deviceState = DeviceReportedState.HasSavedSession(saved, fileSizeBytes = 100)

    vm.next()

    vm.sync.first { it is SyncState.Done || it is SyncState.Failed }
    assertEquals(SyncStep.Syncing, vm.state.value.step)
    assertEquals(1, link.downloads)
  }

  @Test
  fun a_connect_left_with_back_does_not_answer_for_the_next_one() = runTest {
    val abandoned = CompletableDeferred<Unit>()
    link.pendingConnect = abandoned
    val vm = viewModel()
    vm.connectTo(mini)
    vm.back()
    link.pendingConnect = CompletableDeferred()
    vm.next()

    link.connectFailure = FailureReason.LinkTimeout
    abandoned.complete(Unit)

    assertEquals(ConnectState.Connecting, vm.state.value.connect)
  }

  @Test
  fun bluetooth_off_opens_on_the_bluetooth_step_and_turning_it_on_moves_on() = runTest {
    radio.isOff.value = true
    val vm = viewModel()
    assertEquals(SyncStep.Bluetooth, vm.state.value.step)

    radio.isOff.value = false

    assertEquals(SyncStep.PowerOn, vm.state.value.step)
  }

  @Test
  fun bluetooth_turned_off_on_the_device_step_goes_back_to_the_bluetooth_step() = runTest {
    val vm = viewModel()
    vm.next()
    assertEquals(SyncStep.Device, vm.state.value.step)

    radio.isOff.value = true

    assertEquals(SyncStep.Bluetooth, vm.state.value.step)
  }

  /** The link is gone with the radio: the user connects again from the start. */
  @Test
  fun bluetooth_turned_off_after_connecting_resets_the_connect_step() = runTest {
    val vm = viewModel()
    vm.connectTo(mini)
    assertEquals(ConnectState.Connected, vm.state.value.connect)

    radio.isOff.value = true

    assertEquals(SyncStep.Bluetooth, vm.state.value.step)
    assertEquals(ConnectState.Idle, vm.state.value.connect)
  }

  /** The syncer reports a dropped link itself; leaving its screen would hide that. */
  @Test
  fun bluetooth_turned_off_while_syncing_stays_on_the_sync_screen() = runTest {
    val vm = viewModel()
    vm.connectTo(mini)
    vm.next()
    vm.state.first { it.step == SyncStep.Syncing }

    radio.isOff.value = true

    assertEquals(SyncStep.Syncing, vm.state.value.step)
    // Let the sync end while Main is still set: a leftover one fails the test that runs next.
    vm.sync.first { it is SyncState.Done || it is SyncState.Failed }
  }

  @Test
  fun a_recording_session_shows_busy_even_with_bluetooth_off() = runTest {
    recording.value = true
    radio.isOff.value = true

    assertEquals(SyncStep.Busy, viewModel().state.value.step)
  }
}

internal fun savedSession(uuid: Uuid) = Session(
  uuid = uuid.toString(), type = SessionType.MOBILE, status = SessionStatus.DISCONNECTED, name = "saved", tags = emptyList(),
  startTime = Instant.parse("2023-01-01T00:00:00Z"), timeZone = "UTC", measurementInterval = 1.seconds,
)

private class SwitchableRadio : BluetoothRadio {
  override val isOff = MutableStateFlow(false)
  override fun requestEnable() = Unit
}

private object NoKeepAwake : KeepAwake {
  override fun acquire() = Unit
  override fun release() = Unit
}

private object NoSyncHost : BackgroundSessionHost {
  override fun start() = Unit
  override fun stop() = Unit
}

private object NowhereSpecial : PhoneLocation {
  override fun latest(): GeoLocation? = null
  override suspend fun track() = Unit
  override suspend fun awaitFix() = error("unused")
}
