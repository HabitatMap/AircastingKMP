package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import pl.llp.aircasting.record.ConnectScreen
import pl.llp.aircasting.record.PowerOnScreen
import pl.llp.aircasting.record.StorageSyncViewModel
import pl.llp.aircasting.record.SyncBusyScreen
import pl.llp.aircasting.record.SyncConfirmScreen
import pl.llp.aircasting.record.SyncProgressScreen
import pl.llp.aircasting.record.SyncStep
import pl.llp.aircasting.record.progress

/**
 * "Recover & sync data": from the Record tab card and from Settings → AirBeam management.
 * [finishing] is the session to finish afterwards, set by Active's "Finish & sync now".
 */
@Serializable
data class StorageSyncRoute(val finishing: String? = null)

@Composable
fun StorageSyncDestination(finishing: String?, onExit: () -> Unit) {
  val vm = koinViewModel<StorageSyncViewModel> { parametersOf(finishing) }
  val state by vm.state.collectAsStateWithLifecycle()
  val back: () -> Unit = { if (state.step == SyncStep.Bluetooth || state.step == SyncStep.PowerOn) onExit() else vm.back() }

  when (state.step) {
    SyncStep.Busy -> SyncBusyScreen(onExit)
    SyncStep.Confirm -> SyncConfirmScreen(state.estimate, onBack = back, onCancel = onExit, onStart = vm::next)
    SyncStep.Syncing -> {
      val sync by vm.sync.collectAsStateWithLifecycle()
      SyncProgressScreen(sync, onExit)
    }
    SyncStep.Bluetooth, SyncStep.PowerOn, SyncStep.Device, SyncStep.Connect ->
      BluetoothPermissionGate(state.step.progress, onBack = back, onCancel = onExit) {
        when (state.step) {
          SyncStep.Bluetooth -> BluetoothOffStep(state.step.progress, onBack = back, onCancel = onExit)
          SyncStep.PowerOn -> PowerOnScreen(onBack = back, onCancel = onExit, onNext = vm::next, progress = state.step.progress)
          SyncStep.Connect -> ConnectScreen(
            state = state.connect,
            onBack = back,
            onCancel = onExit,
            onNext = vm::next,
            onRetry = back,
            progress = state.step.progress,
          )
          else -> DevicePickerStep(
            selected = state.device,
            progress = state.step.progress,
            onSelect = vm::selectDevice,
            onBack = back,
            onCancel = onExit,
            onNext = vm::next,
          )
        }
      }
  }
}
