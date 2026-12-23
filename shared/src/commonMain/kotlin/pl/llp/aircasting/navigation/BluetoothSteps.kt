package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import pl.llp.aircasting.bluetooth.BluetoothRadio
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.record.DevicePickerScreen
import pl.llp.aircasting.record.DeviceStatusScreen
import pl.llp.aircasting.record.deviceStepUi
import pl.llp.aircasting.scan.ScanViewModel
import pl.llp.aircasting.scan.rememberBluetoothPermission

// The Bluetooth steps the new-session and storage-sync wizards share.

/**
 * Asks for the Bluetooth permission, then shows [content]. The permission is read synchronously, so
 * [content] never flashes behind it. Wrap [BluetoothOffStep] too: Android's enable request needs it.
 */
@Composable
fun BluetoothPermissionGate(progress: Float, onBack: () -> Unit, onCancel: () -> Unit, content: @Composable () -> Unit) {
  val permission = rememberBluetoothPermission()
  if (permission.granted) return content()
  val strings = LocalStrings.current
  DeviceStatusScreen(
    title = strings.bluetoothPermissionTitle,
    body = strings.bluetoothPermissionBody,
    buttonLabel = strings.bluetoothPermissionAllow,
    showChevron = false,
    progress = progress,
    onButton = permission::request,
    onBack = onBack,
    onCancel = onCancel,
  )
}

/** The view model leaves this step by itself once the radio reports Bluetooth on. */
@Composable
fun BluetoothOffStep(progress: Float, onBack: () -> Unit, onCancel: () -> Unit) {
  val strings = LocalStrings.current
  val radio = koinInject<BluetoothRadio>()
  DeviceStatusScreen(
    title = strings.bluetoothOffTitle,
    body = strings.bluetoothOffBody,
    buttonLabel = strings.next,
    progress = progress,
    onButton = radio::requestEnable,
    onBack = onBack,
    onCancel = onCancel,
  )
}

/** Subscribing starts the scan (WhileSubscribed), so it runs only while this step shows. */
@Composable
fun DevicePickerStep(
  selected: DiscoveredAirBeam?,
  progress: Float,
  onSelect: (DiscoveredAirBeam) -> Unit,
  onBack: () -> Unit,
  onCancel: () -> Unit,
  onNext: () -> Unit,
) {
  val scanVm = koinViewModel<ScanViewModel>()
  val scan by scanVm.state.collectAsStateWithLifecycle()
  DevicePickerScreen(
    state = deviceStepUi(scan),
    selected = selected,
    onSelect = onSelect,
    onRescan = scanVm::rescan,
    onBack = onBack,
    onCancel = onCancel,
    onNext = onNext,
    progress = progress,
  )
}
