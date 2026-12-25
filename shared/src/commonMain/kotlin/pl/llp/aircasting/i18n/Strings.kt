package pl.llp.aircasting.i18n

/**
 * All user-facing copy for the app, as plain Kotlin — one instance per locale.
 *
 * Because the copy is Kotlin (not XML), formatting is trivial:
 *  - line breaks: put `\n` in the string, or use a `"""triple-quoted"""` multi-line literal;
 *  - parameterised copy: declare it as a `fun` (e.g. `strings.ageMinutesAgo(3)`), with full
 *    type-safety on the arguments.
 *
 * Add a new language by creating a sibling `object EsStrings : Strings` and registering it in
 * [AppStrings]. The members here are the single source of truth every locale must fill in.
 *
 * An interface rather than a data class on purpose: a constructor taking every string as a
 * parameter hits the JVM's 255-slot method-signature limit (the class then fails to load at
 * runtime). Abstract members have no such cap, and the compiler still rejects a locale `object`
 * that leaves any of them out.
 */
interface Strings {
  // Record tab — start screen
  val recordStartTitle: String
  val recordStartBody: String
  val recordNewSessionTitle: String
  val recordNewSessionBody: String
  val recordRecoverTitle: String
  val recordRecoverBody: String
  // New session wizard — "How will you record?"
  val newSessionMethodTitle: String
  val newSessionMethodBody: String
  val powerOnAirBeamTitle: String
  val powerOnAirBeamBody: String
  val connectingAirBeamTitle: String
  val connectingAirBeamBody: String
  val configuringAirBeamTitle: String
  val configuringAirBeamBody: String
  val airBeamConnectedTitle: String
  val airBeamConnectedBody: String
  val airBeamConnectFailedTitle: String
  val airBeamConnectFailedBody: String
  val newSessionDeviceTitle: String
  val newSessionDeviceBody: String
  val newSessionDeviceAirBeamHeader: String
  val methodMobileTag: String
  val methodMobileTitle: String
  val methodMobileBody: String
  val methodFixedTag: String
  val methodFixedTitle: String
  val methodFixedBody: String
  val methodMicTag: String
  val methodMicTitle: String
  val methodMicBody: String
  val methodMobileName: String
  val methodFixedName: String
  val methodMicName: String
  val methodMobileConfirm: String
  val methodFixedConfirm: String
  val methodMicConfirm: String
  val next: String
  val bluetoothPermissionNeeded: String
  val bluetoothPermissionAllow: String
  // New session wizard — "Name your session"
  val newSessionDetailsTitle: String
  val newSessionDetailsBody: String
  val sessionNameLabel: String
  val sessionNamePlaceholder: String
  val sessionTagsLabel: String
  val sessionTagsPlaceholder: String
  val latestTagsHeader: String
  fun addTagLabel(tag: String): String
  fun removeTagLabel(tag: String): String
  val matchingTagsHeader: String
  fun addNewTag(tag: String): String
  val placementHeader: String
  val placementIndoor: String
  val placementOutdoor: String
  val placementHint: String
  val wifiHeader: String
  val wifiNameLabel: String
  val wifiNamePlaceholder: String
  val wifiNameHint: String
  val wifiPasswordLabel: String
  val wifiPasswordPlaceholder: String
  val wifiPasswordHint: String
  val samplingIntervalHeader: String
  val samplingIntervalHint: String
  fun samplingSeconds(count: Int): String
  fun samplingMinutes(count: Int): String
  // New session wizard — "Ready to start?"
  val newSessionConfirmTitle: String
  val summaryTypeLabel: String
  val summaryNameLabel: String
  val summaryTagsLabel: String
  val summaryIntervalLabel: String
  val startRecording: String
  val preparingLocating: String
  val preparingConfiguring: String
  fun preparingSyncing(percent: Int): String
  // New session wizard — device step states
  val bluetoothPermissionTitle: String
  val bluetoothPermissionBody: String
  val bluetoothOffTitle: String
  val bluetoothOffBody: String
  val locationOffTitle: String
  val locationOffBody: String
  val locationPermissionTitle: String
  val locationPermissionBody: String
  val locationPermissionAllow: String
  val noDevicesTitle: String
  val noDevicesBody: String
  val noDevicesStepPowerOn: String
  val noDevicesStepMoveCloser: String
  val noDevicesStepBluetoothOn: String
  val tryAgain: String
  val refresh: String
  // Onboarding — TODO(design): Figma still has lorem ipsum, this copy needs sign-off
  val onboardingMeasureTitle: String
  val onboardingMeasureBody: String
  val onboardingMapTitle: String
  val onboardingMapBody: String
  val onboardingShareTitle: String
  val onboardingShareBody: String
  val onboardingNext: String
  val onboardingSkip: String
  // Auth — headers
  val authWelcomeTitle: String
  val authWelcomeSubtitle: String
  val authSignInSheetSubtitle: String
  val authSignUpSheetSubtitle: String
  // Auth — tabs & actions
  val authTabSignIn: String
  val authTabSignUp: String
  val authSignInAction: String
  val authSignUpAction: String
  val authNoAccountPrompt: String
  val authHaveAccountPrompt: String
  // Auth — field labels (they float above the input, so they read as instructions)
  val authLoginLabel: String
  val authEmailLabel: String
  val authUsernameLabel: String
  val authPasswordLabel: String
  val authNewPasswordLabel: String
  // Auth — errors the backend can't phrase for us
  val authInvalidCredentials: String
  val authUnexpectedError: String
  // Auth — accessibility labels for icon-only controls
  val authShowPassword: String
  val authHidePassword: String
  val authClearField: String
  // Forgot password
  val authForgotPassword: String
  val forgotPasswordTitle: String
  val forgotPasswordBody: String
  val forgotPasswordEmailLabel: String
  val forgotPasswordSubmit: String
  val forgotPasswordBackToSignIn: String
  val forgotPasswordSent: String
  val forgotPasswordFailed: String

  // Custom data server wizard
  val customServerTitle: String
  val customServerIntroBody: String
  val customServerStep1: String
  val customServerStep2: String
  val customServerStep3: String
  val customServerFormBody: String
  val customServerUrlLabel: String
  val customServerUrlHint: String
  val customServerPortLabel: String
  val customServerPortHint: String
  val customServerUseOfficial: String
  val customServerNext: String
  val customServerTestingTitle: String
  val customServerTestingBody: String
  val customServerTooLong: String
  val customServerVerifiedTitle: String
  fun customServerVerifiedBody(server: String): String
  val customServerFailedTitle: String
  fun customServerFailedBody(server: String): String
  val customServerSave: String
  val customServerEdit: String
  val customServerClearField: String

  // Settings
  fun settingsVersion(version: String): String
  val settingsTagline: String
  val settingsTitle: String
  val settingsAccountTitle: String
  val settingsAccountSubtitle: String
  val settingsAirBeamsTitle: String
  val settingsAirBeamsSubtitle: String
  val settingsAppTitle: String
  val settingsAppSubtitle: String
  val settingsHelpTitle: String
  val settingsHelpSubtitle: String
  val helpSectionActions: String
  val reportProblemTitle: String
  val reportProblemSubtitle: String
  val reportProblemExplainer: String
  val reportProblemNoteLabel: String
  fun reportProblemIncludeEmail(email: String): String
  val reportProblemSend: String
  val reportProblemSentTitle: String
  val reportProblemSent: String
  /** Locale sent to the backend for server-translated copy; must match this object's language. */
  val contentLocale: String
  val settingsAccountSectionHeader: String
  // App settings — section headers
  val appSettingsCommunityHeader: String
  val appSettingsUnitsRegionHeader: String
  val appSettingsDisplayHeader: String
  val appSettingsSensorsHeader: String
  val appSettingsNotificationsHeader: String
  val appSettingsSyncHeader: String
  val appSettingsBackendHeader: String
  // App settings — rows (subtitle only where the design shows a supporting line)
  val appSettingCrowdMap: String
  val appSettingCrowdMapSubtitle: String
  val appSettingDisableMapping: String
  val appSettingDisableMappingSubtitle: String
  val appSettingTemperatureUnits: String
  val appSettingRegionalFormats: String
  val appSettingRegionalFormatsSubtitle: String
  val appSettingLanguage: String
  val appSettingMapType: String
  val appSettingDarkMode: String
  val appSettingMicrophoneCalibration: String
  val appSettingMicrophoneCalibrationSubtitle: String
  val appSettingPushNotifications: String
  val appSettingPushNotificationsSubtitle: String
  val appSettingWifiOnlySync: String
  val appSettingWifiOnlySyncSubtitle: String
  val appSettingCustomDataServer: String
  val appSettingCustomDataServerSubtitle: String

  // App settings — trailing values on the picker rows
  val appSettingValueFahrenheit: String
  val appSettingValueCelsius: String
  val appSettingValueRegionUs: String
  val appSettingValueRegionUk: String
  val appSettingValueRegionCentralEuropean: String
  val appSettingValueRegionNordic: String
  val appSettingValueRegionEastAsian: String
  val appSettingValueMapDefault: String
  val appSettingValueMapSatellite: String
  val languageName: String
  // App settings — choice sheets: full unit names plus the worked example under each
  val appSettingFahrenheit: String
  val appSettingFahrenheitDetail: String
  val appSettingCelsius: String
  val appSettingCelsiusDetail: String
  val unitMiles: String
  val unitKilometers: String

  val accountChangeEmail: String
  val accountChangeUsername: String
  val accountChangePassword: String
  val accountCurrentPasswordLabel: String
  val accountNewPasswordLabel: String
  val accountConfirmPasswordLabel: String
  val accountSignOut: String
  val signOutRecordingTitle: String
  val signOutRecordingBody: String
  val signOutUnsentTitle: String
  val signOutUnsentBody: String
  val signOutAnyway: String
  val ok: String
  val accountDeleteAccount: String
  val accountSave: String
  val accountUpdateFailed: String
  val accountUpdateRefused: String
  val fieldErrorTaken: String
  val fieldErrorBlank: String
  val fieldErrorTooShort: (min: String) -> String
  val fieldErrorTooLong: (max: String) -> String
  val fieldErrorPasswordMismatch: String
  val fieldErrorWrongPassword: String
  val fieldErrorInvalid: String
  val cancel: String
  val done: String
  val deleteAccountConfirmTitle: String
  val deleteAccountConfirmBody: String
  val deleteAccountSendCode: String
  val deleteAccountCodeTitle: String
  fun deleteAccountCodeBody(email: String): String
  val deleteAccountCodeLabel: String
  val deleteAccountCodeInvalid: String
  val deleteAccountResend: String
  // Microphone calibration sheet
  val micLiveReading: String
  val micDecibels: String
  val micCalibrationHint: String
  val micCalibrationOffset: String
  fun micResetOffset(offset: Int): String
  val micDecreaseOffset: String
  val micIncreaseOffset: String
  val micPermissionNeeded: String

  // Accessibility labels for icon-only controls
  val openSettings: String
  val back: String
  val appLogo: String
  // Bottom navigation
  val tabHome: String
  val tabExplore: String
  val tabRecord: String
  val tabActive: String
  val tabMyData: String

  // Error state
  val errorTitle: String
  val errorRetry: String

  // Air quality card — heading & empty states
  val airQualityLabel: String
  val noReadingsTitle: String
  val noReadingsBody: String
  val noLocationTitle: String
  val noLocationBody: String
  val turnOnLocation: String

  // Air quality status, keyed by worst-pollutant level (label + description)
  val aqGoodLabel: String
  val aqGoodDescription: String
  val aqModerateLabel: String
  val aqModerateDescription: String
  val aqUnhealthySensitiveLabel: String
  val aqUnhealthySensitiveDescription: String
  val aqUnhealthyLabel: String
  val aqUnhealthyDescription: String
  val aqHazardousLabel: String
  val aqHazardousDescription: String

  // Pollutant names
  val pollutantPm25: String
  val pollutantNo2: String
  val pollutantOzone: String

  // Nearby stations
  val nearbyStationsTitle: String
  val viewMap: String
  val govMonitor: String

  // Distance & relative time — parameterised, hence functions
  fun distanceAway(miles: Double): String
  val ageJustNow: String
  fun ageMinutesAgo(minutes: Long): String
  fun ageHoursAgo(hours: Long): String
  fun ageDaysAgo(days: Long): String

// Explore — search & filters
  val exploreSearchHint: String
  val exploreFilters: String
  val exploreFilterSource: String
  val exploreFilterParameter: String
  val exploreShowAll: String
  val exploreOnlyAirBeam: String
  val exploreOnlyGovernment: String
  val exploreSourceAirBeam: String
  val exploreSourceGovernment: String
  val exploreParticulateMatter: String
  val exploreNitrogenDioxide: String
  val exploreOzone: String
  val exploreTemperature: String
  val exploreHumidity: String
  val exploreClearAll: String
  val stationNow: String
  val detailsGraph: String
  val detailsMap: String
  // Notes on own mobile sessions — Figma 2174:10249
  /** Sheet title, the text field's label and (later) the details tab: "Notes" in every locale so far. */
  val notesTitle: String
  val notesAdd: String
  val notesEmpty: String
  val notesEditTitle: String
  val notesDelete: String
  val notesDeleteConfirmTitle: String
  val notesDeleteConfirmBody: String
  val notesAddPhoto: String
  val notesRetakePhoto: String
  val notesPhoto: String
  val notesHint: String
  val notesPlaceholder: String
  val notesEmptyError: String
  val notesNoLocationError: String
  val mapFullScreen: String
  val mapExitFullScreen: String
  val mapTooltipClose: String
  val stationMin24h: String
  val stationMax24h: String
  val stationOutdoor: String
  fun exploreShowResults(n: Int?): String
  fun exploreRemoveFilter(name: String): String
  /** Cluster callout: "5 stations". */
  fun exploreClusterStations(n: Int): String
  /** Cluster callout, after the value: "4 µg/m³ avg". */
  val exploreClusterAverage: String
  val exploreZoomIn: String

  // Thresholds
  val colourThresholds: String
  val save: String
  val thresholdsEdit: String
  val thresholdsTitle: String
  val thresholdsHint: String
  val thresholdsReset: String
  val thresholdsInvalid: String
  val thresholdMin: String
  val thresholdLow: String
  val thresholdMedium: String
  val thresholdHigh: String
  val thresholdMax: String
  val locationTitle: String
  val locationBody: String
  val locationSearchHint: String
  val confirmLocation: String
  val myLocation: String

  val wifiShowNearby: String

  val summaryPlacementLabel: String
  val startFailedSignedOut: String
  val startFailedServer: String
  val startFailedWifi: String
  val startFailedUpload: String
  val startFailedNotConnected: String
  val startFailedGeneric: String
  val startFailedSync: String
  val savedSessionTitle: String
  val savedSessionBody: String
  val savedSessionNotOnPhoneBody: String
  val savedSessionSync: String
  val savedSessionDiscard: String
  val startFailedMicBusy: String
  val wifiPermissionHint: String
  val wifiSearching: String

  // Active tab
  val activeMobileSessions: String
  val activeNoMobileTitle: String
  val activeNoMobileBody: String
  val activeStartMobile: String
  val activeTagAirBeamMobile: String
  val activeConnectionLost: String
  val activeFinishRecording: String
  val activeSeeDetails: String
  val activeFinishAndSync: String
  val activeFinishAndDiscard: String
  val activeNoDataTitle: String
  val activeNoDataBody: String
  val activeLookingTitle: String
  val activeLookingBody: String
  fun activeFinishTitle(sessionName: String): String
  val activeFinishBody: String
  val activeKeepRecording: String
  val activeFinishSession: String

  /** "Finish recording" on a Mini V2 that still holds readings: synced before the session ends. */
  val activeFinishSyncTitle: String
  val activeFinishSyncBody: String
  val activeFinishSyncDone: String
  val activeFinishSyncRetry: String
  val activeDiscardAndFinish: String
  val activeFixedSessions: String
  val activeNoFixedTitle: String
  val activeNoFixedBody: String
  val activeStartFixed: String
  val activeTagAirBeamFixed: String
  val activeOffline: String
  val activeWifiLostTitle: String
  val activeWifiLostBody: String
  val activePhoneMicrophone: String
  val activeNoMicTitle: String
  val activeNoMicBody: String
  val activeStartMic: String
  val activeTagPhoneMic: String
  val activeNoMicDataBody: String
  val activeNow: String
  val myDataPastSessions: String
  val myDataViewAll: String
  val myDataNoSessionsTitle: String
  val myDataNoSessionsBody: String
  val myDataSessionAverage: String
  val pastSessionsTitle: String
  val pastSessionsAvg: String
  val pastSessionsMin: String
  val pastSessionsMax: String
  val pastSessionMoreActions: String
  val pastSessionActions: String
  val pastSessionDelete: String
  val pastSessionEdit: String
  val pastSessionRename: String
  val pastSessionEditTags: String
  val pastSessionNameEmpty: String
  val pastSessionEditFailed: String
  val pastSessionShare: String
  val pastSessionShareUnavailable: String
  val pastSessionShareSubject: String
  fun pastSessionShareText(link: String): String
  fun pastSessionDeleteTitle(sessionName: String): String
  val pastSessionDeleteBody: String
  val pastSessionDeleteKeep: String
  val pastSessionDeleteConfirm: String
  val sessionAddToFavorites: String
  val sessionExportCsv: String
  val sessionExportTitle: String
  val sessionExportBody: String
  val sessionExportEmailLabel: String
  val sessionExportEmailPlaceholder: String
  val sessionExportSend: String
  val sessionExportSent: String
  val sessionExportInvalidEmail: String
  val sessionExportNotUploaded: String
  val sessionExportFailed: String
  val sessionSetNotification: String
  val alertsTitle: String
  val alertsIntro: String
  val alertsNotifyAbove: String
  val alertsNotifyBelow: String
  /** "NOW: 8 µg/m³" badge on a stream card. */
  fun alertsNow(value: String, unit: String): String
  /** The line under an enabled stream's values; [below] / [above] null when that one isn't set (never both). */
  fun alertsSummary(stream: String, below: String?, above: String?, unit: String): String
  /** Under a stream whose below value isn't lower than its above value. */
  val alertsCrossed: String
  val alertsHourly: String
  val alertsDaily: String
  val alertsLoadFailed: String
  val alertsSaveFailed: String
  val streamTemperature: String
  val streamHumidity: String
  val networkHeader: String
  val networkWifi: String
  val networkCellular: String
  val wifiLocationOffHint: String
  val wifiTurnOnLocation: String
  val wifiRetryHint: String

  // AirBeam Mini battery notification (legacy BatteryLevelService)
  val batteryNotificationTitle: String
  fun batteryLevel(percent: Int): String
  fun batteryLow(percent: Int): String
  val batteryChannelName: String
  val batteryChannelDescription: String
  val batteryAlertChannelName: String
  val batteryAlertChannelDescription: String
  val batteryNotificationPromptTitle: String
  val batteryNotificationPromptBody: String
  val batteryNotificationPromptAllow: String
  val batteryNotificationPromptDontAllow: String

  // Storage sync wizard ("Recover & sync data", docs/airbeam/03-storage-sync.md §6).
  val storageSyncBusyTitle: String
  val storageSyncBusyBody: String
  val storageSyncConfirmTitle: String
  fun storageSyncConfirmBody(minutes: Int): String
  val storageSyncStart: String
  val storageSyncingTitle: String
  val storageSyncingBody: String
  val storageSyncStepMobile: String
  val storageSyncStepFixedWifi: String
  val storageSyncStepFixedCellular: String
  fun storageSyncLines(lines: Int, reported: Int): String
  fun storageSyncPercent(percent: Int, minutesLeft: Int): String
  val storageSyncUploadingBody: String
  val storageSyncDoneTitle: String
  val storageSyncCleared: String
  val storageSyncKeptCorrupted: String
  val storageSyncUploadPending: String
  val storageSyncNotCleared: String
  val storageSyncUnplug: String
  val storageSyncFailedTitle: String
  val storageSyncNotConnected: String
  val storageSyncTimeout: String
  val storageSyncLinkLost: String
  val storageSyncRejected: String
  val storageSyncUnsupported: String
  val storageSyncNothingCleared: String
  val storageSyncDiscarded: String
  val storageSyncNotOnPhone: String
  val settingsSyncStorageTitle: String
  val settingsSyncStorageSubtitle: String
}
