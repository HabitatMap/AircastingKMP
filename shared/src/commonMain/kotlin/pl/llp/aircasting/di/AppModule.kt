package pl.llp.aircasting.di

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module
import pl.llp.aircasting.active.ActiveFixedSessionsRepository
import pl.llp.aircasting.active.ActiveViewModel
import pl.llp.aircasting.active.StoredActiveSections
import pl.llp.aircasting.mydata.PastSessionsViewModel
import pl.llp.aircasting.mydata.SessionEdits
import pl.llp.aircasting.data.network.RemoteSessionEdits
import pl.llp.aircasting.notes.SessionNotesViewModel
import pl.llp.aircasting.active.SessionDetailsRepository
import pl.llp.aircasting.active.SessionGraphViewModel
import pl.llp.aircasting.active.SessionMapViewModel
import pl.llp.aircasting.auth.AuthRepository
import pl.llp.aircasting.auth.AuthViewModel
import pl.llp.aircasting.auth.ForgotPasswordViewModel
import pl.llp.aircasting.auth.NetworkAuthRepository
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.DefaultAirBeamLink
import pl.llp.aircasting.bluetooth.transport.ble.BleAirBeamConnector
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.StoredAuthSession
import pl.llp.aircasting.data.network.AccountApi
import pl.llp.aircasting.data.network.AppConfigApi
import pl.llp.aircasting.data.network.AuthApi
import pl.llp.aircasting.data.network.ExploreMapApi
import pl.llp.aircasting.data.network.ExportApi
import pl.llp.aircasting.data.network.RemoteSessionExport
import pl.llp.aircasting.export.SessionExport
import pl.llp.aircasting.export.SessionExportViewModel
import pl.llp.aircasting.data.network.FixedSessionsApi
import pl.llp.aircasting.data.network.FixedStationsApi
import pl.llp.aircasting.data.network.FixedStationsRepository
import pl.llp.aircasting.data.network.HttpServerProbe
import pl.llp.aircasting.data.network.MobileSessionsApi
import pl.llp.aircasting.data.network.FixedSessionsSync
import pl.llp.aircasting.data.network.MobileSessionsSync
import pl.llp.aircasting.data.network.SessionsWalk
import pl.llp.aircasting.domain.session.SessionsRefresh
import pl.llp.aircasting.data.local.MobileSessionDetailsRepository
import pl.llp.aircasting.data.local.LocalActiveFixedSessionsRepository
import pl.llp.aircasting.data.local.FixedSessionDetailsRepository
import pl.llp.aircasting.data.network.ServerProbe
import pl.llp.aircasting.data.network.ThresholdAlertsApi
import pl.llp.aircasting.AppEnvironment
import pl.llp.aircasting.alerts.RemoteThresholdAlerts
import pl.llp.aircasting.alerts.ThresholdAlerts
import pl.llp.aircasting.alerts.ThresholdAlertsViewModel
import pl.llp.aircasting.data.network.ThresholdSetsApi
import pl.llp.aircasting.data.network.createAircastingHttpClient
import pl.llp.aircasting.data.local.AccountDataWiper
import pl.llp.aircasting.data.local.InterruptedSessions
import pl.llp.aircasting.data.local.RecordingsSummary
import pl.llp.aircasting.data.network.upload.MobileUploadLoop
import pl.llp.aircasting.diagnostics.CrashContext
import pl.llp.aircasting.diagnostics.CrashReporter
import pl.llp.aircasting.diagnostics.ProblemReporter
import pl.llp.aircasting.diagnostics.SentryProblemReporter
import pl.llp.aircasting.diagnostics.reportedAccount
import pl.llp.aircasting.domain.session.FixedUploadQueue
import pl.llp.aircasting.domain.session.UploadOutbox
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.domain.ThresholdDefaultsSync
import pl.llp.aircasting.explore.ExploreMapRepository
import pl.llp.aircasting.explore.ExploreViewModel
import pl.llp.aircasting.explore.NetworkExploreMapRepository
import pl.llp.aircasting.explore.NetworkStationDetailsRepository
import pl.llp.aircasting.explore.NetworkStationMeasurementsRepository
import pl.llp.aircasting.explore.StationDetailsRepository
import pl.llp.aircasting.explore.StationDetailsViewModel
import pl.llp.aircasting.explore.StationGraphViewModel
import pl.llp.aircasting.explore.StationMeasurementsRepository
import pl.llp.aircasting.explore.refreshing
import pl.llp.aircasting.home.FakeHomeRepository
import pl.llp.aircasting.home.HomeRepository
import pl.llp.aircasting.home.HomeViewModel
import pl.llp.aircasting.onboarding.OnboardingRepository
import pl.llp.aircasting.onboarding.StoredOnboardingRepository
import pl.llp.aircasting.record.NewSessionViewModel
import pl.llp.aircasting.record.PinPickerViewModel
import pl.llp.aircasting.record.RecordingViewModel
import pl.llp.aircasting.record.StorageSyncViewModel
import pl.llp.aircasting.recording.GpsMonitor
import pl.llp.aircasting.recording.FixedSessionRegistrar
import pl.llp.aircasting.recording.FixedSessionStarter
import pl.llp.aircasting.recording.MicrophoneRecorder
import pl.llp.aircasting.recording.RecordingEngine
import pl.llp.aircasting.recording.SessionFinisher
import pl.llp.aircasting.recording.standardOffsetHours
import pl.llp.aircasting.data.network.AccountSessions
import pl.llp.aircasting.recording.storage.SavedSessionCheck
import pl.llp.aircasting.recording.storage.StorageSyncer
import pl.llp.aircasting.recording.storage.SyncActivity
import pl.llp.aircasting.scan.ScanViewModel
import pl.llp.aircasting.settings.account.AccountRepository
import pl.llp.aircasting.settings.account.AccountSignOut
import pl.llp.aircasting.settings.account.AccountViewModel
import pl.llp.aircasting.settings.account.UploadingSignOut
import pl.llp.aircasting.settings.account.NetworkAccountRepository
import pl.llp.aircasting.settings.app.AppSettingsRepository
import pl.llp.aircasting.battery.BatteryMonitor
import pl.llp.aircasting.battery.BatteryNotificationPrompt
import pl.llp.aircasting.i18n.stringsFor
import pl.llp.aircasting.settings.app.AppSettingsViewModel
import pl.llp.aircasting.settings.app.StoredAppSettingsRepository
import pl.llp.aircasting.settings.help.HelpRepository
import pl.llp.aircasting.settings.help.HelpViewModel
import pl.llp.aircasting.settings.help.NetworkHelpRepository
import pl.llp.aircasting.settings.server.CustomDataServerViewModel
import kotlin.time.Clock

/** The mic's own background host: on Android a separate foreground service of type `microphone`. */
val MicrophoneHost = named("microphone")
/** StationDetailsViewModel fed by our own session's live DB flow, not Explore's network fetch. */
val SessionDetailsQualifier = named("sessionDetails")
/** StationDetailsViewModel + StationGraphViewModel for our own fixed session, read from /fixed_sessions. */
val FixedSessionDetailsQualifier = named("fixedSessionDetails")

val recordModule = module {
  single {
    RecordingEngine(
      get(),
      get(),
      get(),
      get(),
      get(),
      get(),
      get(),
      TimeZone.currentSystemDefault()
    )
  }
  single {
    val settings = get<AppSettingsRepository>()
    MicrophoneRecorder(
      levels = get(),
      calibrationOffset = { settings.preferences.value.microphoneCalibrationOffset },
      sessions = get(),
      streams = get(),
      measurements = get(),
      location = get(),
      host = get(MicrophoneHost),
      clock = get(),
      timeZone = TimeZone.currentSystemDefault(),
    )
  }
  viewModel {
    val mic = get<MicrophoneRecorder>()
    val engine = get<RecordingEngine>()
    val finisher = get<SessionFinisher>()
    ActiveViewModel(
      get(), get(), get(), get(), get(), get(),
      finish = { uuid -> if (!mic.finish(uuid)) finisher.finish(uuid) },
      release = { uuid -> engine.goStandalone(uuid) },
      finishing = finisher.state,
      discard = finisher::discard,
      closeSync = finisher::close,
    )
  }
  viewModel(SessionDetailsQualifier) { (uuid: String, sensorName: String?) ->
    val details = MobileSessionDetailsRepository(get<SessionDetailsRepository>(), get())
    StationDetailsViewModel(details.observe(uuid), get(), preferredSensor = sensorName)
  }
  viewModel { (uuid: String, sensorName: String, timeZone: TimeZone) ->
    SessionGraphViewModel(uuid, sensorName, timeZone, get())
  }
  viewModel { (uuid: String, sensorName: String) -> SessionMapViewModel(uuid, sensorName, get()) }
  viewModel { (uuid: String) -> SessionNotesViewModel(uuid, get()) }
  viewModel(FixedSessionDetailsQualifier) { (uuid: String, sensorName: String?) ->
    val details = FixedSessionDetailsRepository(get<SessionDetailsRepository>(), get())
    StationDetailsViewModel(details.observe(uuid), get(), preferredSensor = sensorName)
  }
  viewModel(FixedSessionDetailsQualifier) { (uuid: String, sensorName: String, timeZone: TimeZone) ->
    SessionGraphViewModel(uuid, sensorName, timeZone, FixedSessionDetailsRepository(get<SessionDetailsRepository>(), get()))
  }
  single { FixedSessionRegistrar(get(), get(), TimeZone.currentSystemDefault()) }
  single {
    val settings = get<AppSettingsRepository>()
    BatteryMonitor(get<RecordingEngine>().recording, get(), get()) { stringsFor(settings.preferences.value.language) }
  }
  single { BatteryNotificationPrompt(get()) }
  single {
    val sync = get<FixedSessionsSync>()
    FixedSessionStarter(
      link = get(),
      zoneOffsetHours = {
        val zone = TimeZone.currentSystemDefault()
        zone.standardOffsetHours(Clock.System.todayIn(zone).year)
      },
      register = get<FixedSessionRegistrar>()::register,
      refresh = { uuid -> sync.syncSession(uuid.toString()) },
    )
  }
  viewModelOf(::PastSessionsViewModel)
  viewModelOf(::SessionExportViewModel)
  viewModelOf(::ThresholdAlertsViewModel)
  viewModelOf(::NewSessionViewModel)
  viewModelOf(::PinPickerViewModel)
  factory { SavedSessionCheck(get(), get(), AccountSessions(get(), get(), get())::has) }
  viewModel { RecordingViewModel(get(), get(), get(), get(), get(), get(), get()) }
  // A new syncer per wizard: its state starts Idle, and its importers are one-per-sync.
  factory {
    StorageSyncer(
      get(), get<RecordingEngine>().recording, get(), get(), get(), get(), get(), get(), get(), get(), get(),
      activity = get(),
    )
  }
  single { SyncActivity() }
  single {
    SessionFinisher(get(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Default))
  }
  viewModel { (finishing: String?) -> StorageSyncViewModel(get(), get(), get<RecordingEngine>().recording, get(), finishing) }
}

val onboardingModule = module {
  single<OnboardingRepository> { StoredOnboardingRepository(get()) }
  single { StoredActiveSections(get()) }
}

val bleModule = module {
  single { BleAirBeamConnector() }
  // Process-lifetime scope: the link outlives every screen, like the upload loop.
  single<AirBeamLink> { DefaultAirBeamLink(get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
  viewModelOf(::ScanViewModel)
}

val appSettingsModule = module {
  single<AppSettingsRepository> { StoredAppSettingsRepository(get()) }
  viewModelOf(::AppSettingsViewModel)
  viewModelOf(::CustomDataServerViewModel)
}


val networkModule = module {
  single {
    val settings = get<AppSettingsRepository>()
    val environment = get<AppEnvironment>()
    createAircastingHttpClient(platformHttpEngine()) {
      settings.preferences.value.dataServerUrl ?: environment.backendUrl
    }
  }
  single<ServerProbe> { HttpServerProbe(platformHttpEngine()) }
  // Modern v3 APIs
  single { MobileSessionsApi(get()) }
  single { FixedSessionsApi(get()) }
  single<SessionEdits> { RemoteSessionEdits(get(), get(), get(), get()) }
  single { FixedSessionsSync(get(), get(), get()) }
  single { MobileSessionsSync(get(), get(), get()) }
  single {
    val fixed = get<FixedSessionsSync>()
    val mobile = get<MobileSessionsSync>()
    SessionsWalk(fixed = fixed::syncAll, mobile = mobile::syncAll, auth = get(), clock = get())
  }
  single<SessionsRefresh> { get<SessionsWalk>() }
  single<ActiveFixedSessionsRepository> { LocalActiveFixedSessionsRepository(get(), get()) }
  // Search & Regional Exploration (Home screen)
  single { FixedStationsApi(get()) }
  single { FixedStationsRepository(get(), get()) }
  // Alerts & Export
  single { ThresholdAlertsApi(get()) }
  single<ThresholdAlerts> { RemoteThresholdAlerts(get(), get()) }
  // Thresholds: server defaults, refreshed on app start
  single { ThresholdSetsApi(get()) }
  single { ThresholdDefaultsSync(get(), get()) }
  single { ExportApi(get()) }
  single<SessionExport> { RemoteSessionExport(get()) }
  single<Clock> { Clock.System }
  single<HomeRepository> { FakeHomeRepository() }
  viewModelOf(::HomeViewModel)
}

val accountModule = module {
  single<AuthSession> { StoredAuthSession(get()) }
  single { AccountApi(get()) }
  single { AuthApi(get()) }
  single<AuthRepository> { NetworkAuthRepository(get(), get()) }
  viewModelOf(::AuthViewModel)
  single<AccountRepository> { NetworkAccountRepository(get(), get()) }
  single { AccountDataWiper(get(), get()) }
  single { InterruptedSessions(get()) }
  single<AccountSignOut> { UploadingSignOut(get(), get<MobileUploadLoop>()::drainOnce, get()) }
  viewModelOf(::AccountViewModel)
  viewModelOf(::ForgotPasswordViewModel)
}

val exploreModule = module {
  single { ExploreMapApi(get()) }
  single<ExploreMapRepository> { NetworkExploreMapRepository(get()) }
  viewModelOf(::ExploreViewModel)
  single<StationDetailsRepository> { NetworkStationDetailsRepository(get()) }
  viewModel { (uuid: String) -> StationDetailsViewModel(get<StationDetailsRepository>().refreshing(uuid), get()) }
  single<StationMeasurementsRepository> { NetworkStationMeasurementsRepository(get<ExploreMapApi>()) }
  viewModel { (uuid: String, stream: StationStream, timeZone: TimeZone) ->
    StationGraphViewModel(uuid, stream, timeZone, get())
  }
}

val helpModule = module {
  single { AppConfigApi(get()) }
  single<HelpRepository> { NetworkHelpRepository(get()) }
  viewModelOf(::HelpViewModel)
  single { RecordingsSummary(get()) }
  single<ProblemReporter> {
    SentryProblemReporter(get<RecordingsSummary>()::text, CoroutineScope(SupervisorJob() + Dispatchers.Default))
  }
}

fun initKoin(environment: AppEnvironment, extra: KoinAppDeclaration = {}) = startKoin {
  extra()
  modules(
    module { single { environment } },
    platformModule(),
    databaseModule,
    bleModule,
    networkModule,
    accountModule,
    appSettingsModule,
    onboardingModule,
    recordModule,
    uploadModule,
    exploreModule,
    helpModule,
  )
}.also {
  startUploadLoop(it.koin)
  clearSessionsOnSignOut(it.koin)
  walkSessionsOnSignIn(it.koin)
  startRecordingEngine(it.koin)
  startCrashContext(it.koin)
  refreshThresholdDefaults(it.koin)
}

private fun startRecordingEngine(koin: Koin) {
  val engine = koin.get<RecordingEngine>()
  val mic = koin.get<MicrophoneRecorder>()
  val battery = koin.get<BatteryMonitor>()
  val interrupted = koin.get<InterruptedSessions>()
  CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
    interrupted.recover() // first: afterwards RECORDING means recording in this process
    launch { engine.run() }
    launch { mic.run() }
    launch { battery.run() }
  }
}


/** Only where the platform provides a [CrashReporter]. A failure here must not take the app down. */
private fun startCrashContext(koin: Koin) {
  val context = CrashContext(
    reporter = koin.getOrNull<CrashReporter>() ?: return,
    link = koin.get<AirBeamLink>().state,
    airBeamSession = koin.get<RecordingEngine>().recordingUuid,
    micSession = koin.get<MicrophoneRecorder>().recordingUuid,
    account = reportedAccount(koin.get<AuthSession>().state, koin.get<AppSettingsRepository>().preferences),
    sync = koin.get<SyncActivity>().phase,
    mtu = koin.get<AirBeamLink>()::mtu,
    countPending = koin.get<UploadOutbox>()::countPending,
    countPendingFixed = koin.get<FixedUploadQueue>()::countAll,
    lastFix = koin.get<GpsMonitor>()::lastFix,
  )
  val onFailure = CoroutineExceptionHandler { _, e -> Logger.withTag("CrashContext").w(e) { "report keys stopped" } }
  CoroutineScope(SupervisorJob() + Dispatchers.Default + onFailure).launch { context.run() }
}

/** Runs for the life of the process; nothing cancels it. */
private fun startUploadLoop(koin: Koin) {
  val loop = koin.get<MobileUploadLoop>()
  CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { loop.run() }
}

/** Runs for the life of the process; nothing cancels it. */
private fun clearSessionsOnSignOut(koin: Koin) {
  val wiper = koin.get<AccountDataWiper>()
  CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { wiper.wipeWhenSignedOut() }
}

/** Runs for the life of the process: the list walk at launch (if signed in) and on every sign-in. */
private fun walkSessionsOnSignIn(koin: Koin) {
  val walk = koin.get<SessionsWalk>()
  CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { walk.walkOnEverySignIn() }
}

/** One-shot, fire-and-forget. On failure the stored defaults (first launch: the bundled seed) stay. */
private fun refreshThresholdDefaults(koin: Koin) {
  val sync = koin.get<ThresholdDefaultsSync>()
  CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
    try {
      sync.refresh()
    } catch (e: Exception) {
      Logger.withTag("Thresholds").w(e) { "threshold_sets refresh failed; keeping stored defaults" }
    }
  }
}