package pl.llp.aircasting.navigation

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.img_location_off
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import pl.llp.aircasting.bluetooth.BluetoothRadio
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.record.AirBeamLocationScreen
import pl.llp.aircasting.record.ConfiguringScreen
import pl.llp.aircasting.record.ConnectScreen
import pl.llp.aircasting.battery.BatteryNotificationDialog
import pl.llp.aircasting.battery.BatteryNotificationPrompt
import pl.llp.aircasting.battery.rememberNotificationPermission
import pl.llp.aircasting.record.DevicePickerScreen
import pl.llp.aircasting.record.DeviceStatusScreen
import pl.llp.aircasting.record.NewSessionStep
import pl.llp.aircasting.record.NewSessionViewModel
import pl.llp.aircasting.record.PinPickerViewModel
import pl.llp.aircasting.record.PowerOnScreen
import pl.llp.aircasting.record.RecordMethodScreen
import pl.llp.aircasting.record.RecordingMethod
import pl.llp.aircasting.record.RecordingViewModel
import pl.llp.aircasting.record.SessionConfirmScreen
import pl.llp.aircasting.record.SessionDetailsScreen
import pl.llp.aircasting.record.StartState
import pl.llp.aircasting.record.deviceStepUi
import pl.llp.aircasting.record.progress
import pl.llp.aircasting.record.rememberLocationPermission
import pl.llp.aircasting.record.rememberLocationServices
import pl.llp.aircasting.record.rememberWifiNetworks
import pl.llp.aircasting.record.OnSavedSession
import pl.llp.aircasting.record.PrepareStep
import pl.llp.aircasting.record.SavedSessionDialog
import pl.llp.aircasting.record.startFailure
import pl.llp.aircasting.recording.storage.SyncState
import pl.llp.aircasting.record.steps
import pl.llp.aircasting.scan.ScanUiState
import pl.llp.aircasting.scan.ScanViewModel
import pl.llp.aircasting.scan.rememberBluetoothPermission
import pl.llp.aircasting.settings.mic.rememberMicrophonePermission

/** [method]: a [RecordingMethod] name to skip the method step with; null opens on it. A String, not the enum, so the route needs no custom NavType. */
@Serializable
data class NewSessionRoute(val method: String? = null)

@Composable
fun NewSessionDestination(
  route: NewSessionRoute,
  onExit: () -> Unit,
  onStarted: () -> Unit,
) {
  val vm = koinViewModel<NewSessionViewModel>()
  // Before the state is read, so the method step never shows for a frame.
  val startMethod = route.method?.let(RecordingMethod::valueOf)
  remember(vm) { startMethod?.let(vm::startWith) }
  val recorder = koinViewModel<RecordingViewModel>()
  val state by vm.state.collectAsStateWithLifecycle()
  val startState by recorder.startState.collectAsStateWithLifecycle()
  LaunchedEffect(startState) { if (startState == StartState.Started) onStarted() }
  val sessionRegistered by recorder.sessionRegistered.collectAsStateWithLifecycle()
  LaunchedEffect(sessionRegistered) { if (sessionRegistered) vm.lockToWifi() }
  // Entered with a method, the wizard has no method step to go back to: its first step leaves.
  val firstStep = state.form.steps(state.bluetoothOff).first { startMethod == null || it != NewSessionStep.Method }
  val back: () -> Unit = { if (state.step == firstStep) onExit() else vm.back() }

  // Every method needs the phone's location: mobile measurements are mapped by its fix, a fixed
  // session's Wi-Fi list needs it (Android scan results, iOS current SSID) and its pin starts there.
  // So past the method step the wizard waits for location services, then the permission (legacy
  // NewSessionController.goToFirstStep and its permission result). Each screen leaves by itself
  // once its condition holds.
  val locationServices = rememberLocationServices()
  val locationPermission = rememberLocationPermission()
  if (state.step != NewSessionStep.Method) {
    val strings = LocalStrings.current
    if (locationServices.off) {
      DeviceStatusScreen(
        title = strings.locationOffTitle,
        body = strings.locationOffBody,
        buttonLabel = strings.next,
        image = Res.drawable.img_location_off,
        progress = state.step.progress,
        onButton = locationServices::turnOn,
        onBack = back,
        onCancel = onExit,
      )
      return
    }
    if (!locationPermission.granted) {
      DeviceStatusScreen(
        title = strings.locationPermissionTitle,
        body = strings.locationPermissionBody,
        buttonLabel = strings.locationPermissionAllow,
        showChevron = false,
        image = Res.drawable.img_location_off,
        progress = state.step.progress,
        onButton = locationPermission::request,
        onBack = back,
        onCancel = onExit,
      )
      return
    }
  }

  when (state.step) {
    NewSessionStep.Method -> RecordMethodScreen(
      selected = state.form.method,
      onSelect = vm::select,
      onBack = back,
      onCancel = onExit,
      onNext = vm::next,
    )
    NewSessionStep.Details -> SessionDetailsScreen(
      state = state,
      onRename = vm::rename,
      onEditTagDraft = vm::editTagDraft,
      onCommitTag = vm::commitTagDraft,
      onAddTag = vm::addTag,
      onRemoveTag = vm::removeTag,
      onIndoor = vm::setIndoor,
      onWifiName = vm::editWifiName,
      onWifiPassword = vm::editWifiPassword,
      wifiNetworks = if (state.form.method == RecordingMethod.AirBeamFixed) rememberWifiNetworks() else null,
      onInterval = vm::setInterval,
      onCellular = vm::setCellular,
      onBack = back,
      onCancel = onExit,
      onNext = vm::next,
    )
    NewSessionStep.Confirm -> {
      val micPermission = rememberMicrophonePermission()
      val needsMic = state.form.method == RecordingMethod.PhoneMicrophone
      // Legacy: a Mini's mobile session first asks for notifications, for its battery ones.
      val notifications = rememberNotificationPermission()
      val batteryPrompt = koinInject<BatteryNotificationPrompt>()
      var askNotifications by remember { mutableStateOf(false) }
      if (askNotifications) {
        BatteryNotificationDialog(
          onAllow = {
            askNotifications = false
            notifications.request { recorder.start(state.form) }
          },
          onDontAllow = {
            askNotifications = false
            batteryPrompt.dismiss()
            recorder.start(state.form)
          },
          onDismiss = { askNotifications = false },
        )
      }
      // Start tapped before the grant: carry on by itself once the user allows it.
      var startOnGrant by remember { mutableStateOf(false) }
      LaunchedEffect(startOnGrant, micPermission.isGranted) {
        if (startOnGrant && micPermission.isGranted) {
          startOnGrant = false
          recorder.start(state.form)
        }
      }
      (startState as? StartState.SavedSessionFound)?.let { found ->
        SavedSessionDialog(
          canSync = found.canSync,
          onSync = { recorder.start(state.form, OnSavedSession.Sync) },
          onDiscard = { recorder.start(state.form, OnSavedSession.Discard) },
          onDismiss = recorder::clearFailure,
        )
      }
      val sync by recorder.sync.collectAsStateWithLifecycle()
      val onConfirmBack = { recorder.clearFailure(); back() }
      // A fixed start waits for the AirBeam's first upload (Mini V2: up to 30 s): a full waiting
      // screen, like Connecting, instead of a disabled Start button.
      if (state.form.method == RecordingMethod.AirBeamFixed && startState == StartState.Preparing(PrepareStep.Configuring)) {
        ConfiguringScreen(onBack = onConfirmBack, onCancel = onExit)
        return
      }
      SessionConfirmScreen(
        state = state,
        preparing = (startState as? StartState.Preparing)?.step,
        syncPercent = (sync as? SyncState.DownloadingV2)?.percent ?: 0,
        failure = LocalStrings.current.startFailure(startState),
        onBack = onConfirmBack,
        onCancel = onExit,
        onStart = {
          if (needsMic && !micPermission.isGranted) {
            startOnGrant = true
            micPermission.request()
          } else if (batteryPrompt.shouldAsk(state.form, notifications.granted)) {
            askNotifications = true
          } else {
            recorder.start(state.form)
          }
        },
      )
    }
    NewSessionStep.Location -> {
      val picker = koinViewModel<PinPickerViewModel>()
      val pickerState by picker.state.collectAsStateWithLifecycle()
      AirBeamLocationScreen(
        state = state,
        picker = pickerState,
        onSearch = picker::search,
        onSelectPlace = picker::selectPlace,
        onLocateMe = picker::locateMe,
        onFlownTo = picker::onFlownTo,
        onPinMoved = vm::placePin,
        onBack = back,
        onCancel = onExit,
        onConfirm = vm::next,
      )
    }
    NewSessionStep.Bluetooth, NewSessionStep.PowerOn, NewSessionStep.Device, NewSessionStep.Connect -> {
      val strings = LocalStrings.current
      // Permission state is read synchronously, so this gate never flashes the screen behind it.
      // It also guards the Bluetooth step: Android's enable request needs BLUETOOTH_CONNECT.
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
        NewSessionStep.Bluetooth -> {
          val radio = koinInject<BluetoothRadio>()
          DeviceStatusScreen(
            title = strings.bluetoothOffTitle,
            body = strings.bluetoothOffBody,
            buttonLabel = strings.next,
            progress = NewSessionStep.Bluetooth.progress,
            onButton = radio::requestEnable,
            onBack = back,
            onCancel = onExit,
          )
        }
        NewSessionStep.PowerOn -> PowerOnScreen(onBack = back, onCancel = onExit, onNext = vm::next)
        NewSessionStep.Connect -> {
          val connectState by recorder.connectState.collectAsStateWithLifecycle()
          // Try again returns to the picker: the AirBeam may need a re-pick (legacy pops back too).
          ConnectScreen(
            state = connectState,
            onBack = back,
            onCancel = onExit,
            onNext = vm::next,
            onRetry = back,
          )
        }
        else -> {
          // Subscribing starts the scan (WhileSubscribed), so it runs only while the picker shows.
          val scanVm = koinViewModel<ScanViewModel>()
          val scan by scanVm.state.collectAsStateWithLifecycle()
          DevicePickerScreen(
            state = deviceStepUi(scan),
            selected = state.form.device,
            onSelect = vm::selectDevice,
            onRescan = scanVm::rescan,
            onBack = back,
            onCancel = onExit,
            onNext = {
              state.form.device?.let(recorder::connect)
              vm.next()
            },
          )
        }
      }
    }
  }
}

