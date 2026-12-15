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
import pl.llp.aircasting.recording.BackgroundSessionHost
import pl.llp.aircasting.recording.KeepAwake
import pl.llp.aircasting.recording.PhoneLocation
import pl.llp.aircasting.recording.storage.StorageSyncer
import pl.llp.aircasting.recording.storage.SyncState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class StorageSyncViewModelTest {
  private val link = FakeAirBeamLink()
  private val recording = MutableStateFlow(false)
  private val mini = DiscoveredAirBeam(DeviceId("id-mini"), "AirBeamMini-1234", AirBeamDevice.Mini.V2)

  @BeforeTest
  fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private fun viewModel(): StorageSyncViewModel {
    val db = testDatabase()
    val sessions = LocalSessionRepository(db.sessionQueries)
    val queue = LocalFixedUploadQueue(db.fixedUploadQueueQueries)
    val syncer = StorageSyncer(
      link, recording, sessions, LocalMeasurementStreamRepository(db.measurementStreamQueries),
      LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries), NowhereSpecial, queue,
      FixedStorageUploader(FixedSessionsApi(createAircastingHttpClient(MockEngine { error("no network") })), queue, StoredAuthSession(MapSettings())),
      NoKeepAwake, NoSyncHost,
    )
    return StorageSyncViewModel(link, syncer, recording)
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
    val vm = viewModel()
    vm.connectTo(mini)
    assertEquals(ConnectState.Connected, vm.state.value.connect)
    link.deviceState = DeviceReportedState.HasSavedSession(Uuid.random(), fileSizeBytes = 1_000_000)

    vm.next()

    // estimate() reads the DB on the IO dispatcher: wait for the step to move on.
    assertEquals(SyncStep.Confirm, vm.state.first { it.step != SyncStep.Connect }.step)
    assertEquals(0, link.downloads)
  }

  @Test
  fun a_short_sync_starts_right_after_connecting() = runTest {
    val vm = viewModel()
    vm.connectTo(mini)
    link.deviceState = DeviceReportedState.HasSavedSession(Uuid.random(), fileSizeBytes = 100)

    vm.next()

    vm.sync.first { it is SyncState.Done || it is SyncState.Failed }
    assertEquals(SyncStep.Syncing, vm.state.value.step)
    assertEquals(1, link.downloads)
  }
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
