package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import pl.llp.aircasting.bluetooth.BluetoothRadio
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.record.ConnectScreen
import pl.llp.aircasting.record.DevicePickerScreen
import pl.llp.aircasting.record.DeviceStatusScreen
import pl.llp.aircasting.record.PowerOnScreen
import pl.llp.aircasting.record.StorageSyncViewModel
import pl.llp.aircasting.record.SyncBusyScreen
import pl.llp.aircasting.record.SyncConfirmScreen
import pl.llp.aircasting.record.SyncProgressScreen
import pl.llp.aircasting.record.SyncStep
import pl.llp.aircasting.record.deviceStepUi
import pl.llp.aircasting.record.progress
import pl.llp.aircasting.scan.ScanViewModel
import pl.llp.aircasting.scan.rememberBluetoothPermission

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
    SyncStep.Bluetooth, SyncStep.PowerOn, SyncStep.Device, SyncStep.Connect -> {
      val strings = LocalStrings.current
      val permission = rememberBluetoothPermission()
      if (!permission.granted) {
        DeviceStatusScreen(
          title = strings.bluetoothPermissionTitle,
          body = strings.bluetoothPermissionBody,
          buttonLabel = strings.bluetoothPermissionAllow,
          showChevron = false,
          progress = state.step.progress,
          onButton = permission::request,
          onBack = back,
          onCancel = onExit,
        )
      } else when (state.step) {
        // The view model leaves this step by itself once the radio reports Bluetooth on.
        SyncStep.Bluetooth -> {
          val radio = koinInject<BluetoothRadio>()
          DeviceStatusScreen(
            title = strings.bluetoothOffTitle,
            body = strings.bluetoothOffBody,
            buttonLabel = strings.next,
            progress = SyncStep.Bluetooth.progress,
            onButton = radio::requestEnable,
            onBack = back,
            onCancel = onExit,
          )
        }
        SyncStep.PowerOn -> PowerOnScreen(onBack = back, onCancel = onExit, onNext = vm::next, progress = SyncStep.PowerOn.progress)
        SyncStep.Connect -> ConnectScreen(
          state = state.connect,
          onBack = back,
          onCancel = onExit,
          onNext = vm::next,
          onRetry = back,
          progress = SyncStep.Connect.progress,
        )
        else -> {
          // Subscribing starts the scan (WhileSubscribed), so it runs only while the picker shows.
          val scanVm = koinViewModel<ScanViewModel>()
          val scan by scanVm.state.collectAsStateWithLifecycle()
          DevicePickerScreen(
            state = deviceStepUi(scan),
            selected = state.device,
            onSelect = vm::selectDevice,
            onRescan = scanVm::rescan,
            onBack = back,
            onCancel = onExit,
            onNext = vm::next,
            progress = SyncStep.Device.progress,
          )
        }
      }
    }
  }
}
