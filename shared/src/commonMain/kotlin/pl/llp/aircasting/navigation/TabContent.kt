package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.llp.aircasting.home.HomeScreen
import pl.llp.aircasting.home.HomeViewModel
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import pl.llp.aircasting.notes.NoteEditorSheet
import pl.llp.aircasting.notes.SessionNotesViewModel
import pl.llp.aircasting.notes.rememberPhotoCapture
import pl.llp.aircasting.active.ActiveScreen
import pl.llp.aircasting.active.ActiveViewModel
import pl.llp.aircasting.domain.ExploreFilters
import pl.llp.aircasting.domain.MeasurementType
import pl.llp.aircasting.explore.ExploreScreen
import pl.llp.aircasting.explore.ExploreViewModel
import pl.llp.aircasting.export.SessionExportHost
import pl.llp.aircasting.export.SessionExportViewModel
import pl.llp.aircasting.mydata.MyDataScreen
import pl.llp.aircasting.mydata.PastSessionsViewModel
import pl.llp.aircasting.mydata.menuActions
import pl.llp.aircasting.record.RecordStartScreen
import pl.llp.aircasting.record.RecordingMethod

@Composable
fun TabContent(
  tab: AppTab,
  onRequestLocation: () -> Unit = {},
  onOpenSettings: () -> Unit = {},
  onStartNewSession: (RecordingMethod?) -> Unit = {},
  onOpenStation: (uuid: String) -> Unit = {},
  onOpenSession: (uuid: String, sensorName: String?) -> Unit = { _, _ -> },
  onOpenPastSessions: () -> Unit = {},
  onOpenFixedSession: (uuid: String, sensorName: String?) -> Unit = { _, _ -> },
  onOpenAlerts: (uuid: String) -> Unit = {},
  onRecoverData: () -> Unit = {},
  onFinishAndSync: (uuid: String) -> Unit = {},
) {
  // The `when` below disposes a tab when another is picked, and its rememberSaveable state with it.
  // The holder keeps each tab's state while it is away: scroll positions, Explore's search text.
  val saveableState = rememberSaveableStateHolder()
  saveableState.SaveableStateProvider(tab.name) {
    when (tab) {
      AppTab.Home -> HomeRoute(onRequestLocation, onOpenSettings)
      AppTab.Record -> RecordStartScreen(
        onStartNewSession = { onStartNewSession(null) },
        onRecoverData = onRecoverData,
      )
      AppTab.Explore -> ExploreRoute(onOpenStation)
      AppTab.Active -> ActiveRoute(
        onStartNewSession, onOpenSession, onOpenFixedSession, onOpenAlerts, onFinishAndSync,
      )
      AppTab.MyData -> MyDataRoute(onOpenPastSessions, onOpenSession, onOpenFixedSession)
    }
  }
}

@Composable
private fun MyDataRoute(
  onViewAllPast: () -> Unit,
  onOpenSession: (String, String?) -> Unit,
  onOpenFixedSession: (String, String?) -> Unit,
) {
  val vm = koinViewModel<PastSessionsViewModel>()
  val export = koinViewModel<SessionExportViewModel>()
  val state by vm.state.collectAsStateWithLifecycle()
  // Also on the return from the background: the walk is throttled, so this costs nothing right after one.
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onShown() }
  MyDataScreen(
    state,
    onSelectStream = vm::selectStream,
    onViewAllPast = onViewAllPast,
    onSeeDetails = onOpenSession,
    onSeeFixedDetails = onOpenFixedSession,
    onOpenActions = vm::openActions,
    menuActions = vm.menuActions(export::open),
    onRefresh = vm::refresh,
  )
  SessionExportHost(export)
}

@Composable
private fun ActiveRoute(
  onStartNewSession: (RecordingMethod) -> Unit,
  onOpenSession: (String, String?) -> Unit,
  onOpenFixedSession: (String, String?) -> Unit,
  onOpenAlerts: (String) -> Unit,
  onFinishAndSync: (String) -> Unit,
) {
  val vm = koinViewModel<ActiveViewModel>()
  val scope = rememberCoroutineScope()
  val export = koinViewModel<SessionExportViewModel>()
  val state by vm.state.collectAsStateWithLifecycle()
  ActiveScreen(
    state = state,
    onSelectStream = vm::selectStream,
    onToggleSection = vm::toggleSection,
    onFinish = vm::requestFinish,
    onFinishAndSync = { uuid ->
      scope.launch {
        vm.releaseForSync(uuid) // first: the wizard opens on Busy while the engine holds the session
        onFinishAndSync(uuid)
      }
    },
    onConfirmFinish = vm::confirmFinish,
    onDismissFinish = vm::dismissFinish,
    onDiscardAndFinish = vm::discardAndFinish,
    onCloseFinishSync = vm::closeFinishSync,
    onStartMobileSession = { onStartNewSession(RecordingMethod.AirBeamMobile) },
    onStartFixedSession = { onStartNewSession(RecordingMethod.AirBeamFixed) },
    onStartMicSession = { onStartNewSession(RecordingMethod.PhoneMicrophone) },
    onSeeDetails = onOpenSession,
    onSeeFixedDetails = onOpenFixedSession,
    onOpenActions = vm::openActions,
    onCloseActions = vm::closeActions,
    onAddNote = vm::addNote,
    onExport = { uuid ->
      vm.closeActions()
      export.open(uuid)
    },
    onSetNotification = { card ->
      vm.closeActions()
      onOpenAlerts(card.uuid)
    },
    onRefresh = vm::refresh,
  )
  state.addingNote?.let { AddNoteSheet(it, onClose = vm::closeNote) }
  SessionExportHost(export)
}

/**
 * The Active card's Add note: the details screen's note sheet, opened over the tab. One
 * [SessionNotesViewModel] per session, keyed by uuid in the tab's ViewModel store.
 */
@Composable
private fun AddNoteSheet(sessionUuid: String, onClose: () -> Unit) {
  val notes = koinViewModel<SessionNotesViewModel>(key = "notes-$sessionUuid") { parametersOf(sessionUuid) }
  val sheet by notes.sheet.collectAsStateWithLifecycle()
  LaunchedEffect(sessionUuid) { notes.openAdd() }
  val photoCapture = rememberPhotoCapture(onPhoto = notes::attachPhoto)
  NoteEditorSheet(
    sheet, onSave = notes::save, onDelete = notes::delete,
    // Also after a save: the sheet slides out, then dismisses.
    onDismiss = {
      notes.dismiss()
      onClose()
    },
    onTakePhoto = photoCapture::launch, loadPhoto = notes::photo,
  )
}

@Composable
private fun HomeRoute(onRequestLocation: () -> Unit, onOpenSettings: () -> Unit) {
  val vm = koinViewModel<HomeViewModel>()
  val state by vm.state.collectAsStateWithLifecycle()
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
  HomeScreen(
    state = state,
    onRetry = vm::refresh,
    onRequestLocation = onRequestLocation,
    onOpenSettings = onOpenSettings,
  )
}

@Composable
private fun ExploreRoute(onOpenStation: (String) -> Unit) {
  val vm = koinViewModel<ExploreViewModel>()
  val state by vm.state.collectAsStateWithLifecycle()
  ExploreScreen(
    state = state,
    onCameraIdle = vm::onCameraIdle,
    onOpenFilters = vm::openFilters,
    onEditFilters = vm::editFilters,
    onConfirmFilters = vm::confirmFilters,
    onDismissFilters = vm::dismissFilters,
    onApplyFilters = vm::applyFilters,
    onSearchPlaces = vm::searchPlaces,
    onSelectPlace = vm::selectPlace,
    onFlownTo = vm::onFlownTo,
    onOpenStation = onOpenStation,
    onSelectCluster = vm::selectCluster,
    onDismissCluster = vm::dismissCluster,
    onZoomIntoCluster = vm::zoomIntoCluster,
  )
}
