# Crash reporting and diagnostics

Both apps report to **Sentry**, project `habitatmap/aircasting-mobile`
(<https://habitatmap.sentry.io/projects/aircasting-mobile/>), next to the backend's `aircasting-api` and
the web's `aircasting-web`. HabitatMap has a sponsored account.

Firebase Crashlytics, which the legacy app uses, ran alongside it on Android and was removed on 2026-12-23.

## How it works

Nothing reports to Sentry directly, except problem reports: log with Kermit and `CrashReportLogWriter` does the rest.

| Kermit | Sentry |
|---|---|
| Verbose, Debug | nothing |
| Info, Warn | breadcrumb |
| Error, with or without an exception | breadcrumb + non-fatal |

- **Breadcrumbs only travel with a crash, ANR or non-fatal**, the last 100 of them.
  Sentry adds its own: activity lifecycle, connectivity and battery changes.
- **Use `Error` for things we'd want to fix.** An
  expected failure (offline, a refused password, a retry) is a `Warn`.
- **Don't log the same `Error` on every pass of a loop.** Each one uploads both log files, up to 1 MB, and our
  Sentry plan holds 10 GB of attachments a month. `MobileMeasurementUploader` logs rows it can't send once per
  session, and `MobileSessionUpload` a stream without a `sensor_type_id` once.
- **Never log credentials, email, location, Wi-Fi names or server URLs** at Debug or above: those lines
  leave the device, in reports or the log file. Exceptions that quote a server payload (Ktor, kotlinx.serialization) are replaced by
  their type and status. Uncaught exceptions are not: Sentry takes those as they are.
- An error logged without an exception becomes a `LoggedError` whose trace starts at the log call, so
  each call site is its own issue.

### Log file

Debug and above also go to a log file on the phone (`startLogFile`, `LogFile.kt`), across app
restarts. **Every Sentry event carries both log files as attachments**: crashes, non-fatals and
problem reports. Same line format and rules as breadcrumbs, with a UTC
time:

```
2026-12-21T06:30:14.340147Z I/AccountDataWiper: signed out: wiping account data
```

- `aircasting.log` grows to 512 KB, then replaces `aircasting.1.log`: at most 1 MB on disk.
- Android: `noBackupFilesDir/logs`, which is not backed up and never cleared by the system. iOS:
  `Library/Caches/logs`, which is not backed up but can be cleared when storage runs low.
- Written on `Dispatchers.IO` through a queue of 1,000 lines, so logging never waits for the disk; on
  a crash the last few lines may not have reached the file, but they are in the crash report.
- Signing out leaves the log alone: it holds no account data.
- To read it on a debug build: `adb shell run-as pl.llp.aircasting cat no_backup/logs/aircasting.log`.

Failures are logged where they happen. So the log also shows the normal run before a failure, these
are logged on success too, at Info unless noted:

| Tag | Lines |
|---|---|
| `App` | each launch, with release and environment |
| `Screens` | foreground, background, each screen (route class name, no arguments) and tab |
| `AirBeamLink` | connected, connect failed (reason), dropped, reconnected and resumed (attempts), disconnecting |
| `RecordingEngine`, `MicrophoneRecorder` | recording started, first reading (and how long after the start), stopped, left recording on the AirBeam alone; readings that arrived with no session recording (Warn; one line per connection, with the count and time range); each Active sync, below |
| `SessionFinisher` | "Finish recording" that waits for an Active sync, the user discarding the rest of it, or the AirBeam dropping meanwhile (Warn; the session stays open) |
| `BleConnection` | MTU; the state a Mini V2 reports on connect and each change, or none in time (Warn); raw V2 frames, `Storage chunk` for those of a storage sync (Verbose) |
| `SessionUpload` | created, finished or deleted on the server |
| `Upload` | measurements uploaded per pass, with the count (Debug; once a minute while recording) |
| `Gps` | age and accuracy of the last fix (Debug; once a minute while recording) |
| `StorageSync` | storage sync started (AirBeam model), and one summary when it ends (below) |
| `MobileSessionsSync`, `FixedSessionsSync` | list walk complete (sessions on the server, gone) or incomplete |

A storage sync ends with one summary line (`SyncReport`), for "I synced and my data isn't there":

```
Cleared in 3m 20s, download 3m 12s; Mobile 4212 of 4212 lines, 2 corrupt; FixedWifi 0 of 0 lines, 0 corrupt; first corrupt line: 9 fields, 61 characters; mobile readings: 3980 stored, 228 already here, 0 skipped; fixed readings: 0 queued, 0 left
```

- It starts with the `SyncOutcome`, `Failed <reason>`, or `Interrupted`: the user left the wizard, or the app threw.
- **Lines**: received of announced by the firmware. Fewer than announced means lines were lost on the way, which
  the corruption gate does not notice. Mini V1's count may include its uuid lines, which we don't count
  (not checked on hardware).
- **Mini V2** has `13 of 26 bytes` instead, and the estimate next to the real download time.
- **Skipped** readings had no session or stream on this phone to go into; `StorageImport` says which session. All of
  a Mini V2's are skipped when it wasn't restarted before the sync: it then names no saved session.
- **Left** is what this sync's fixed sessions still have to upload; it is missing when the upload was not reached.
- **These endings are also an `Error`**, so they reach Sentry without a problem report: the AirBeam stopped sending
  or refused to send, too many corrupt lines, and storage cleared although mobile readings were skipped (they are
  gone). A lost link and a failed upload stay warnings. A refused discard or clear is reported by `BleConnection`.
- Never the text of a corrupt line: an AirBeam3 line holds a location.

An **Active sync** (a Mini V2 replaying what it stored, newest first, after a reconnect) logs one line when it ends:

```
<uuid>: Active sync quiet, 744 readings saved, back to 2026-12-25T07:31:59Z, missing since 2026-12-25T07:31:58Z
```

- **Quiet**: nothing more came for 3 s, so it is taken as complete. **Interrupted** (Warn): the AirBeam dropped, or the
  session was finished or left on its own, before that.
- **Missing since** is the last reading saved before the drop. **Back to** well after it means the time between is not
  on the phone: the AirBeam still has it, unless the session was finished, which wipes it.
- Never an `Error`: a drop or a discard is not ours to fix, and the AirBeam doesn't say how much it holds.

Not logged: each reading, and the Active tab's fixed-session poll every minute, which would fill the file.

### Report a problem

Settings → Help → **Report a problem**: the user writes a note, and `SentryProblemReporter` sends a
"Problem report" event (level info, so one issue groups them all) with the note as its user feedback.
Read them under **User Feedback** in Sentry; each links to its event, log attached. Sentry keeps the
report on the phone while offline. The account's email goes along only if the user ticks "Include my
email", which starts unticked; we never send their name.

Each report also carries `recordings.txt` (`RecordingsSummary`): the five newest sessions on the phone,
with uuid, type, AirBeam model, start and end, measurements not uploaded, and per stream the number of
readings, first and last, and the longest gap. No names, tags, locations or values. It counts only what
the phone holds: a session downloaded from the server has no readings until its details are opened, and a
fixed one keeps 24 hours.

Below them it lists the fixed readings from AirBeam storage that still wait for upload (`fixed_upload_queue`), per
session: how many, oldest and newest. The part is missing when none wait.

### Report keys

`CrashContext` keeps these current; every crash, ANR and non-fatal carries them. In Sentry they are
tags, so issues can be searched by them, e.g. `link:Reconnecting`.

| Key | Values |
|---|---|
| `link` | `Idle`, `Connecting`, `Connected`, `Reconnecting`, `Failed <reason>` |
| `airbeam` | last AirBeam talked to, e.g. `AirBeam Mini V2`; missing if none since launch |
| `airbeam_id` | that AirBeam's hardware id, from its advertised name, e.g. `24587CACA6B4`: the same on every phone, so one faulty unit shows up as one id. `unknown` when the name has none |
| `airbeam_session`, `mic_session` | uuid of the session recording now, or `none`; both can record at once |
| `sync` | the storage sync: `starting`, `downloading`, `downloading Mobile` (or `FixedWifi`, `FixedCellular`), `uploading`, `clearing`; otherwise `off` |
| `mtu` | Bluetooth MTU of the last connection; `unknown` when it was gone before we read it. Below about 483 an AirBeam3's storage lines are cut (`airbeam/03-storage-sync.md` §3); iOS picks it itself |
| `pending_uploads` | mobile measurements still to upload, refreshed every minute |
| `pending_fixed_uploads` | fixed readings from AirBeam storage still to upload, refreshed every minute. Only a storage sync sends them, and a Mini V2 has already wiped its copy |
| `gps` | while recording, refreshed every minute: `no fix`, or e.g. `fix 3s old, accuracy 12 m`; otherwise `off`. Never coordinates |

A fixed session records on the AirBeam itself, so it never shows up as a session here.

Legacy (`util/exceptions/ErrorHandler.kt`) logged only the message shown to the user, reported the
exception and its cause as two issues, and set the **email as user id**.

### Whose report it is

The user id is the **backend's account id** (`id` of `GET /api/user.json`), so one person's reports stay
together across phones and reinstalls. Never the email or username; look the id up in the backend.

- Signed out, Sentry uses its own random id per install, which changes on a reinstall or cleared data.
- **On a custom data server too** (`reportedAccount`): its account 42 is not HabitatMap's 42.
- An account signed in before this was added has no stored id until its profile is next fetched (opening
  Settings → Account) or it signs in again.
- Reports are therefore linked to an account: the privacy policy must say so, and account deletion has to
  cover them.

## Setup

- One project and one DSN for both apps, in `SentryCrashReporter.kt` (shared code). A DSN only lets
  the app send events, so it is safe in git. Tell the apps apart with `os.name`.
- **Debug and QA builds send too**, as environments `debug` and `qa`; filter the Sentry UI by
  `environment:release` or `environment:qa`. See [Environments](../README.md#environments).
- We set the release ourselves (`pl.llp.aircasting@5.4.1-exp+312`, `org.habitatmap.AirCasting@1.0+1`):
  Sentry KMP 0.30.0 sends none otherwise.
- **iOS links Sentry Cocoa through `swiftPMDependencies`**, pinned to the version the KMP SDK was built
  against (9.35.0 for 0.30.0; see its release notes). Bump both together. The first resolve
  downloads every variant of Sentry's framework, about 1.6 GB; after that it is cached.
- **iOS: the C++ exception monitor is off** (`enableUnhandledCppExceptionMonitoring`). With it on, a
  Kotlin exception that escapes into iOS code (a dispatch block, a Compose or UIKit callback) is
  reported as an unnamed `ExceptionObjHolderImpl` C++ exception instead of the Kotlin exception.
- **Requests are not recorded** (`withoutRequests`, `enableCaptureFailedRequests = false`). By default
  Sentry's iOS SDK adds each request as a breadcrumb and sends an event for every 5xx, both with the
  host and the full query: the user's email (session export), the map area (Explore), or a custom data
  server. Our own log lines still say which call failed.
- **iOS stack frames get names from the dSYM**, which the Xcode build phase "Upload dSYM to Sentry"
  sends on every build that makes one (QA and Release, and so every archive). See below.
- iOS reports an `Error` log as one issue per call site only by luck of the message: Kotlin/Native
  traces can't be trimmed like Android's (`startingAtCaller`).
- No alert emails yet: Sentry's automatic "high priority issues" rule is disabled.
- Sentry stores no IP address, but works out a city from it (`user.geo`).
- To check by hand on Android: `adb shell am crash pl.llp.aircasting`, then start the app again; the
  crash shows up in Sentry within seconds. iOS has no such command: throw from a temporary
  `dispatch_after` block, and don't run it under the debugger, which catches the crash first.

### Readable stack traces

**iOS.** Kotlin/Native puts debug info in the static `Shared` framework, and Xcode's dSYM for the app
carries it, so one dSYM per build names both Kotlin and Swift frames, with file and line
(`dsymCheckCrash`, `KoinIos.kt:21`). The build phase "Upload dSYM to Sentry" (last in the iosApp
target) uploads it, with the matching source files for code context (the repo is public).

- Runs only when the build makes a dSYM (`DEBUG_INFORMATION_FORMAT = dwarf-with-dsym`: QA and Release).
- Needs the [Sentry CLI](https://cli.sentry.dev) (`curl https://cli.sentry.dev/install -fsS | bash`,
  into `~/.local/bin`) and `SENTRY_AUTH_TOKEN` in `iosApp/Configuration/Secrets.xcconfig`
  (gitignored): an org token with only the `org:ci` scope, meant for uploads and releases from builds.
  Get it from Sentry → Settings → Auth Tokens, or `sentry token create habitatmap/<name>`.
- Without either, a QA or Release build warns and goes on; **an archive fails**, since a shipped build
  without its dSYM has unreadable crash reports.
- The script phases set `showEnvVarsInLog = 0`: Xcode otherwise prints every build setting into the
  build log, the token included.
- Sentry dedupes: a build whose dSYM is already there uploads nothing.
- On the simulator, system frames (libdispatch, UIKit) stay unnamed: Sentry has symbols for device
  OS builds, not simulator ones.

**Android.** Release builds aren't minified (`isMinifyEnabled = false`), so traces arrive readable as
they are. Turning R8 on needs the mapping uploaded for each build: add the Sentry Android Gradle
plugin (`io.sentry.android.gradle`) with `autoUploadProguardMapping` and the same kind of token.
