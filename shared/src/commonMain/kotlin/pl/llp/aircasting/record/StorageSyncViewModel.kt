package pl.llp.aircasting.record

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.bluetooth.storage.V2SyncEstimate
import pl.llp.aircasting.recording.storage.StorageSyncer
import pl.llp.aircasting.recording.storage.SyncState
import kotlin.time.Duration

/** The storage-sync wizard's steps (`03-storage-sync.md` §6), in order. */
enum class SyncStep {
  /** A session records over the link: syncing would cut it, so the wizard stops here. */
  Busy,
  PowerOn,
  Device,
  Connect,
  /** Mini V2 only, when the estimate is over [V2SyncEstimate.ConfirmAbove]. */
  Confirm,
  Syncing,
}

data class SyncWizardState(
  val step: SyncStep = SyncStep.PowerOn,
  val device: DiscoveredAirBeam? = null,
  val connect: ConnectState = ConnectState.Idle,
  val estimate: Duration = Duration.ZERO,
)

/** Wizard progress bar: Busy and the device steps share the new-session wizard's look. */
val SyncStep.progress: Float
  get() = ordinal.toFloat() / (SyncStep.entries.size - 1)

/**
 * Drives the "Recover & sync data" wizard: power on, pick, connect, (confirm), sync. The sync
 * itself is [StorageSyncer]'s; this only decides which screen shows.
 */
class StorageSyncViewModel(
  private val link: AirBeamLink,
  private val syncer: StorageSyncer,
  private val recording: Flow<Boolean>,
  private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : ViewModel() {
  private val _state = MutableStateFlow(SyncWizardState())
  val state: StateFlow<SyncWizardState> = _state.asStateFlow()
  val sync: StateFlow<SyncState> = syncer.state

  /** We connected: leaving must disconnect (the syncer does it itself once a sync ran). */
  private var openedLink = false

  init {
    viewModelScope.launch { if (recording.first()) _state.update { it.copy(step = SyncStep.Busy) } }
  }

  fun selectDevice(device: DiscoveredAirBeam) = _state.update { it.copy(device = device) }

  fun next() {
    val current = _state.value
    when (current.step) {
      SyncStep.PowerOn -> _state.update { it.copy(step = SyncStep.Device) }
      SyncStep.Device -> current.device?.let(::connect)
      SyncStep.Connect -> if (current.connect == ConnectState.Connected) viewModelScope.launch { afterConnect() }
      SyncStep.Confirm -> startSync()
      SyncStep.Busy, SyncStep.Syncing -> Unit
    }
  }

  fun back() {
    when (_state.value.step) {
      SyncStep.Device -> _state.update { it.copy(step = SyncStep.PowerOn) }
      SyncStep.Connect, SyncStep.Confirm -> {
        disconnect()
        _state.update { it.copy(step = SyncStep.Device, connect = ConnectState.Idle) }
      }
      SyncStep.Busy, SyncStep.PowerOn, SyncStep.Syncing -> Unit
    }
  }

  private fun connect(device: DiscoveredAirBeam) {
    _state.update { it.copy(step = SyncStep.Connect, connect = ConnectState.Connecting) }
    viewModelScope.launch {
      // Re-checked here: connecting replaces the app's one link, which would end that session.
      if (recording.first()) return@launch _state.update { it.copy(step = SyncStep.Busy) }
      openedLink = true
      val connected = link.connect(device) is LinkState.Connected
      _state.update { it.copy(connect = if (connected) ConnectState.Connected else ConnectState.Failed) }
    }
  }

  private suspend fun afterConnect() {
    val estimate = syncer.estimate()
    _state.update { it.copy(estimate = estimate) }
    if (estimate > V2SyncEstimate.ConfirmAbove) _state.update { it.copy(step = SyncStep.Confirm) } else startSync()
  }

  private fun startSync() {
    _state.update { it.copy(step = SyncStep.Syncing) }
    viewModelScope.launch { syncer.sync() }
  }

  private fun disconnect() {
    if (openedLink) appScope.launch { link.disconnect() }
    openedLink = false
  }

  /** Leaving mid-sync cancels it: the syncer still releases the wake lock and disconnects. */
  override fun onCleared() = disconnect()
}
