# AirCasting — Kotlin Multiplatform Architecture Plan

> **Purpose.** The target architecture for rewriting AirCasting as a Kotlin Multiplatform
> (Android + iOS) app. This is a **general architecture / scaffolding plan** — not a
> line-by-line migration. Designs may still change; the goal now is a *modular skeleton* the
> team can build features into.
>
> **Derived from** [`DOMAIN_KNOWLEDGE.md`](./DOMAIN_KNOWLEDGE.md) (what the app does) — read
> that first. The seams below come straight from the KEEP/PLATFORM/CHANGE-LIKELY tags there.
>
> **Non-goal.** Designs and some features may change (no designs yet). This doc fixes the
> *boundaries*, not the pixels. Core functionality must stay: connect AB2 / AB3 / Mini V1 /
> Mini V2, record mobile + fixed sessions, display them.

---

## 1. Guiding Principles

1. **Maximize `commonMain`.** Domain models, state machines, parsing, averaging, thresholds,
   sync orchestration, repositories (as interfaces), ViewModels, API DTOs — all shared. The
   knowledge base shows most business logic is already platform-agnostic and merely
   *entangled* with Android APIs, not dependent on them.
2. **One driver seam per hard boundary.** Device (BLE/BT), persistence, networking, location,
   background execution, secure storage each get a single interface in `commonMain` with
   `actual` implementations per platform. Nothing else touches platform APIs.
3. **Flows over EventBus.** The greenrobot EventBus is the biggest structural debt. Replace
   it with explicit `Flow`/`SharedFlow` streams and suspend calls. This alone clarifies the
   recording/measurement pipeline (which currently has 3 divergent paths).
4. **Unidirectional data flow.** DB is the single source of truth; ViewModels expose
   `StateFlow`; UI is a pure function of state. Compose Multiplatform on both platforms
   (or shared VM + native UI if CMP-on-iOS is deferred — decide early, see §7).
5. **Backward-compatible behavior, not code.** The V1 and V2 firmware paths, both session
   types, and the load-bearing rules (`DOMAIN_KNOWLEDGE.md` §10) must all survive. The *code*
   is rewritten; the *behavior* is preserved and verified against those rules.

---

## 2. Module Decomposition

```
:core            kotlinx-datetime, coroutines setup, Result types, logging, expect utils
:domain          pure models + enums + state machines + business rules   (NO platform deps)
                 └ Session/Measurement/Stream/Threshold/Note, Level banding,
                   display averaging (read-side bucketing), recording state machine, threshold color levels
:data:db         SQLDelight schema (.sq) + queries + column adapters      (KEEP + PLATFORM driver)
:data:network    Ktor client + kotlinx.serialization DTOs + API service   (KEEP + PLATFORM engine)
:data:settings   multiplatform-settings wrapper (auth token, prefs)       (PLATFORM secure storage)
:data:repo       repository impls over db+network (interfaces in :domain)
:ble             SensorDriver interface + 4 device drivers                (KEEP protocol + PLATFORM GATT)
:recording       shared recording engine (state machine over driver+repo) (KEEP)
:sync            sync orchestrators per device/transport                  (KEEP + PLATFORM)
:location        LocationProvider interface                               (PLATFORM)
:presentation    shared ViewModels (StateFlow), presentation state        (KEEP)
:app-android     Android entry, Compose UI, actual drivers, foreground services
:app-ios         iOS entry, SwiftUI/CMP, actual drivers, background modes
```

Dependency direction (arrows point to dependencies):
```
app-* ──▶ presentation ──▶ recording ──▶ ble
                    │            │          │
                    └──────▶ data:repo ◀────┘
                                 │
                    ┌────────────┼────────────┐
                 data:db     data:network   data:settings
                    └────────────┴────────────┘
                                 ▼
                              domain ──▶ core
```
`:domain` and `:core` depend on nothing platform-specific. Everything else layers on top.

> **Start coarser than this.** 13 Gradle modules on day one = slow sync, a `build.gradle.kts`
> + source-set ceremony per module, and a steep tax on a team still learning KMP. The layers
> above are the *target* seams, not the day-one layout. Begin with a handful —
> `:core`, `:domain`, `:data`, `:ble`, `:shared` (presentation) — and split a module out only
> when a real boundary starts to hurt (build coupling, ownership, a genuine reuse need).
> Splitting later is cheap; merging back is not. The vertical bring-up order (§8) doesn't need
> all 13 modules up front.

---

## 3. The Device Seam (the modular crux)

This is what makes AB2 / AB3 / Mini V1 / Mini V2 pluggable — the whole point of the rewrite.
Today it's split across `AirBeamConnector` (lifecycle) + `AirBeamBleConfigurator` (driver) +
Nordic `BleManager` inheritance. Invert that: **protocol logic sits above a thin transport.**

```kotlin
// :ble commonMain — one interface, four implementations
interface SensorDriver {
    val deviceType: DeviceType
    fun connect(device: DeviceDescriptor): Flow<ConnectionState>
    suspend fun sendAuth(config: AuthConfig)                 // no-op for V2
    suspend fun configureSession(config: SessionConfig)
    val measurements: Flow<RawMeasurement>                   // live stream
    fun sync(request: SyncRequest): Flow<SyncProgress>       // historical/manual
    suspend fun setTime(epoch: Long)
    suspend fun discardSession()
    fun disconnect()
}
```

- **Implementations** (in `:ble`, `commonMain` where possible):
  - `AirBeam2Driver` — classic SPP. **Android-only** (`actual` stub / unsupported on iOS).
  - `AirBeamV1BleDriver` — AB3 + Mini V1 (ASCII-hex protocol; `HexMessagesBuilder` +
    `ResponseParser` move to `commonMain` verbatim minus `android.util.Base64`).
  - `AirBeamMiniV2Driver` — binary LE (parse/build logic to `commonMain`; ByteBuffer →
    `kotlinx-io`/okio).
- **Transport is a plain `interface` in `commonMain`, NOT an `expect class`.**
  ```kotlin
  interface GattTransport {             // impls: Android (Nordic/Kable) · iOS (CoreBluetooth/Kable)
      fun connect(id: String): Flow<GattEvent>
      suspend fun write(char: Uuid, bytes: ByteArray)
      fun observe(char: Uuid): Flow<ByteArray>   // notify + indicate
      suspend fun requestMtu(mtu: Int)
  }
  interface BleScanner {                // service-UUID-filtered scan (fixes today's gap)
      fun scan(serviceUuids: List<Uuid>): Flow<ScanResult>
  }
  ```
  **Why interface, not `expect/actual` for anything with behaviour/lifecycle:** an
  `expect class` is compiler-bound to exactly one `actual` per target — you cannot fake it in
  `commonTest`, so the shared `RecordingEngine` and driver logic become untestable without a
  device; no polymorphism, no DI substitution; and adding a param breaks every `actual` at
  compile time. Use an interface in `commonMain` and inject the platform impl via Koin.
  **Rule: `expect/actual` is reserved for pure *leaf* utilities** (gzip/base64, the
  `SqlDriver` factory, dispatchers, the `Settings` backing store) — never for driver seams.
  This applies equally to `LocationProvider` and `BackgroundSessionHost` (already interfaces
  above — keep them that way).
- **Factory** routes by device type + scanned service UUID (replaces
  `AirBeamConnectorFactory` + the brittle `AirBeamMiniFallbackConnector`): scan with a
  service-UUID filter, so Mini V1 vs V2 is known *before* connect — no connect-then-fallback.
- **Strongly consider [Kable](https://github.com/JuulLabs/kable)** (KMP BLE): it provides
  scan + connect + an observable `state: Flow` on Android *and* iOS in `commonMain`, which
  directly satisfies the observable-connection requirement (`docs/airbeam/01-connecting.md`
  §5) and the service-UUID-filtered scan (§4). Adopting it means you write **zero**
  `expect/actual` GATT — `GattTransport`/`BleScanner` become thin wrappers over Kable, or you
  use Kable's API directly. See §7 decision #3.

**AB2 decision required (§7):** SPP has no iOS path. Keep it behind an Android-only driver
that returns `DeviceType.unsupported` on iOS, or drop AB2 from the rewrite.

---

## 4. Recording Engine (biggest structural win)

Today recording logic is scattered across `RecordingHandlerImpl`, `AirBeamConnector`,
`SessionManager`, foreground services, and EventBus — with **three divergent measurement
paths** (V1-observer, V2-direct-DB, fixed-download). Collapse to **one shared engine**:

```kotlin
// :recording commonMain
class RecordingEngine(
    private val driver: SensorDriver,
    private val sessions: SessionRepository,
    private val measurements: MeasurementRepository,
    private val scope: CoroutineScope,
) {
    val state: StateFlow<RecordingState>            // NEW→RECORDING→DISCONNECTED→FINISHED
    suspend fun start(config: SessionConfig)
    suspend fun stop()
    // driver.measurements + driver.sync(...) both funnel into one save pipeline
}
```

- **Unify the measurement pipeline:** live + sync + (for fixed) downloaded measurements all
  flow through one `saveMeasurements()` path with the dedup rule (`INSERT … IGNORE` on the
  unique index). No more V1-vs-V2 fork.
- **State machine** is `Session.Status` transitions, pure `commonMain`.
- **No averaging in the engine.** The legacy `AveragingService` (in-place down-sampling of
  stored rows) is **not ported**. Stored measurements stay at native resolution forever;
  averaging is a read-side, display-only concern (graph/map/stats bucket raw rows when
  rendering). See `DOMAIN_KNOWLEDGE.md` §7 and load-bearing rule #4.
- **Background execution** is the one platform escape hatch: recording must survive
  backgrounding. `expect` a `BackgroundSessionHost` — Android = foreground service
  (`FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE`), iOS = Core Bluetooth background mode +
  state restoration. The engine itself stays platform-neutral; the host just keeps the
  process alive and holds the engine's scope.
- **Fixed sessions** don't record locally — the engine for fixed just creates the backend
  session, configures the device, and hands off to the download service (§5).
- **A "preparing" step between Start and recording** (partly built, 2026-10-22). Start used to
  configure the device immediately, so readings arrived before the phone had a GPS fix
  (`DOMAIN_KNOWLEDGE.md` §3, "Start waits for a real fix").
  - **Built:** `StartState.Preparing(step)` with `PrepareStep.Locating` → `Configuring`
    (`RecordingViewModel`). The confirm screen's Start button shows the current step, disabled.
    **Configure only once there's a real fix** (`PhoneLocation.awaitFix()`), and **never block
    forever:** after `LocatingTimeout` (10 s) it continues automatically.
  - **Built:** GPS is warmed while the wizard is open — `NewSessionViewModel` is the "wizard
    open" owner; `TrackedPhoneLocation` shares one GPS session between it and the engine.
  - **Not yet:** `CreatingOnServer` (fixed) and `Syncing` (`NotSyncedFailure` → sync, then
    start) steps; a generic progress screen; a "Start without location" button; skipping the
    wait for locationless sessions (none exist yet); fixed sessions' own rule.
  - **Not yet:** run preparation in the engine's process scope with an explicit cancel, not in
    `viewModelScope`. Backing out mid-configure can still leave the device configured with no
    session row.

---

## 5. Data Layer

### Persistence — SQLDelight (`:data:db`)
- **Raw measurements are immutable** — never averaged/down-sampled/deleted by the app
  (only by session deletion cascade). No `averaging_frequency` column.
  **Exception (*decided 2026-11-25*): our own fixed sessions' rows**, which are a mirror of the backend
  (the only source of truth), not readings the phone recorded. `FixedSessionsSync.syncMeasurements` keeps
  only the 24 h before each stream's newest reading, like legacy `RemoveOldMeasurementsService`; nothing
  is lost, the backend still has it. Sign-out deletes them entirely (`AccountDataWiper`).
- Port the Room schema (v38) to `.sq` files — as a redesign, not a copy. Preserve the
  measurements dedup key, now `PRIMARY KEY (stream_id, time)` on `measurements` (the legacy
  `session_id` in that index was redundant — a stream belongs to one session — and v3 dedups
  on `(stream, timestamp)` too), plus `measurement_interval` and `session_token`.
- **No `active_sessions_measurements` table.** The legacy rolling live buffer (10h of rows,
  >998-row guard) existed because Room couldn't cheaply tail a growing table. The live view is
  now a windowed query on `measurements` (`ORDER BY time DESC LIMIT ?`, an index walk on the
  PK), so there is one table and one write path. Batch inserts still go in one
  `transaction {}`.
- Column adapters for `Date`→`Instant`, tags list, `Session.Status/Type`, `DeviceType`.
- `expect` the driver: `AndroidSqliteDriver` / `NativeSqliteDriver`.
- DAOs → SQLDelight queries returning `Flow` (`.asFlow().mapToList()`). The
  `SessionWith*DBObject` relation projections become explicit join queries.
- Migrations → `.sqm`. Decide whether to carry the old Room migration history or start the
  KMP DB fresh at a new baseline (recommended: fresh baseline = current schema, since the
  rewrite is a new install target — but confirm the upgrade story for existing users).
  **Experimental phase (*decided 2026-11-24*): no `.sqm` migrations** — schema changes edit the `.sq`
  `CREATE TABLE` directly and testers reinstall. Revisit before a production release; the first real
  migration must cope with iOS opening the DB with foreign keys ON (a table rebuild's `DROP` would
  cascade-delete child rows).

### Networking — Ktor + kotlinx.serialization (`:data:network`)
- One `HttpClient` (OkHttp engine Android, Darwin iOS) with `ContentNegotiation(json)`,
  `Logging` (level gated on debug), and per-request `Bearer` user-token auth (`aircastingBearerAuth`).
- Port every DTO to `@Serializable` (`@SerialName`, `@JsonNames` for the `alternate` cases).
- **Preserve the HTTPS force-upgrade** and base-URL/port construction logic.
- **gzip+Base64 params:** `expect` the gzip/base64 (okio has both, may not need expect).
- **V2 binary upload:** ByteBuffer → `kotlinx-io` `Buffer`; `Bearer` per-session token.
- **Offline handling:** a Ktor plugin / connectivity `expect` replacing the synthetic-503
  interceptor.

### Timestamp handling — the highest-risk port
Reproduce the wall-clock-as-UTC convention (`DOMAIN_KNOWLEDGE.md` §6, V2 guide §8a) with
`kotlinx-datetime`: `beTimeZone(isIndoor)` → `TimeZone.currentSystemDefault()` vs
`TimeZone.UTC`; V2 binary → raw epoch seconds. **Write round-trip tests first** — this is the
easiest thing to silently break.

### Settings — multiplatform-settings (`:data:settings`)
Keep the `Settings` wrapper API; swap the backing store. **Upgrade auth token to secure
storage** (`expect`: EncryptedSharedPreferences/Keystore on Android, Keychain on iOS) — it's
plaintext today. Preserve backend URL/port on logout.

### Repositories (`:data:repo`)
Interfaces in `:domain`, impls here. Extract interfaces for all current repos (only
`MeasurementsRepository` is one today). Business rules (`getLevel`, threshold find-or-create,
status transitions) move into `:domain`.

---

## 6. Presentation

- **Shared ViewModels** in `:presentation` exposing `StateFlow<UiState>` + intent functions.
  Anchor on the already-portable pieces: `SessionPresenter` (per-tab display state + stream
  selection), `SessionsObserver` diff logic, `SearchFollowViewModel`, chart/heatmap data
  shaping, `MeasurementColor` level math.
- `LiveData` → `StateFlow`; EventBus → collected `Flow`s.
- **Charts & maps stay platform-native** — share the *data* (entries, target zones, heatmap
  grid, bounding box), render per platform (Compose chart lib / Swift Charts;
  Google Maps SDK on both. iOS imports it with Kotlin's SwiftPM import (swiftPMDependencies, Alpha); classes come in under swiftPMImport.Aircasting.shared"). The Xcode project links the
  generated local package `iosApp/KotlinMultiplatformLinkedPackage/` — it is **committed**
  (CI checkout needs it); regenerate after changing `swiftPMDependencies` with
  `XCODEPROJ_PATH=iosApp/iosApp.xcodeproj ./gradlew :shared:integrateLinkagePackage` (output
  lands relative to `shared/`, move it into `iosApp/`). Build with `xcodebuild -scheme`, not
  `-target` — `-target` can't find SwiftPM module maps. Return semantic threshold **levels** from shared code; resolve colors
  in the UI.
- **"Missing package product 'KotlinMultiplatformLinkedPackage'" when running iOS from Android
  Studio** means a Swift package failed to download, not that the project is broken. Seen with
  Studio 2026.1.2 and Xcode 26.6: Xcode's git service rejects Studio's helper process ("Communication
  with the service was interrupted" in the build log), so Studio can't fetch a package it doesn't
  have yet. Expect it after adding or bumping anything in `swiftPMDependencies`, or on a new machine.
  Studio keeps its own DerivedData, so building in Xcode doesn't help. Let `xcodebuild` download
  the packages into Studio's folder, then run again (if several folders match, use the one whose
  `info.plist` points at this checkout):
  ```
  xcodebuild -resolvePackageDependencies -project iosApp/iosApp.xcodeproj -scheme iosApp \
    -derivedDataPath ~/Library/Caches/Google/AndroidStudio<version>/DerivedData/iosApp-<hash>
  ```
- Navigation: **shared** Compose navigation (Navigation Compose Multiplatform) owns the back
  stack on both platforms. The SwiftUI shell keeps only the tab bar and presents the
  Compose-owned stacks — see §6.1 and §6.2. ~~On iOS navigation is native.~~ *(superseded
  2026-08-03 — see §6.2.)*

### 6.1 iOS UI Strategy — RESOLVED

**Decision: native SwiftUI *shell* + shared Compose Multiplatform screens/components, with
SKIE used only where needed.** Not full-native SwiftUI, and not CMP-everywhere-with-its-own-nav.

Structure:
```
SwiftUI shell (iOS)              ← TabView / NavigationStack — nav chrome only, holds NO domain data
  └─ ComposeUIViewController { }  ← each screen is shared Compose (M3), reads its own shared VM
```

**Why this fits the team** (experienced Android/Compose devs, new to KMP, minimal SwiftUI):
1. **Skill match.** SwiftUI surface is confined to the shell (`TabView`, `NavigationStack`,
   `UIViewControllerRepresentable`, a nav coordinator). Small, bounded, learnable — a good
   SwiftUI on-ramp without betting the app on Swift. Screens stay in Compose (team strength).
2. **Write UI once.** Full-native would duplicate every screen (Compose + SwiftUI) forever.
   Shell approach: UI written once in Compose, shell written once. One place to fix bugs.
3. **Minimal interop.** Full-native routes *every* screen's VM state across the Kotlin↔Swift
   boundary → pervasive SKIE. The shell approach crosses far less (see data flow below).
4. **Escape hatch.** The shell already hosts native. If one screen's CMP feel/perf is
   unacceptable, rewrite *that screen* in SwiftUI later — localized, not pre-paid app-wide.
5. **Learning goal.** The shell is small enough for the team to *write and understand* the
   SwiftUI themselves. Principle: **learn the shell, do not outsource it to a code agent** —
   an agent-written native UI is an iOS half the team can't fluently debug, review, or
   maintain, which defeats the point of the rewrite.

**Data flow — one thin seam, and it carries navigation, not data:**
```
Shared VM (Kotlin) ──StateFlow<UiState>──▶ Compose screen (Kotlin)   [same language, no bridge]
       ▲                                          │
       └──────── intent fns (Kotlin call) ────────┘
                          ▲
                          │  ONLY route objects cross Kotlin↔Swift here
                          ▼
                 SwiftUI shell (tab + nav path; knows zero domain data)
```
- Domain data is **Kotlin → Compose**, never touches Swift. No double translation.
- The shell hears only: "navigate to route X", "go back", "tab changed". Routes are
  id-carrying enums made `Hashable`/`Identifiable`.
- **Feed native chrome (nav-bar title/subtitle) from route metadata, not live VM state** — so
  Swift stays data-free.
- **SKIE** (preferred over KMP-NativeCoroutines: zero-annotation, and it bridges our many
  sealed/enum states to exhaustive Swift `switch`) is needed **only** if a *live* value must
  feed native chrome (e.g. live AQI in a glass toolbar). Otherwise it is not required.

**Liquid Glass (iOS 26) — deferred, two viable paths when we want it:**
- **Native shell path:** native `TabView`/`NavigationStack` apply real system Liquid Glass
  for free (iOS 26 only; fallback to full-Compose nav below 26). Cost: a navigation-bridge
  (forward Compose `NavHost` routes to SwiftUI via callbacks; hide Compose chrome via a
  `LocalUseNativeNavigation` CompositionLocal). Glass on iOS only; Android stays flat.
- **Shared-shader path** (e.g. `Kyant0/AndroidLiquidGlass`, `kmp` branch — AGSL on Android,
  SkSL/Skia on iOS): real refraction/highlights, **glass on both platforms**, one codebase,
  no native nav split. Trade-offs: no fluid merge/morph animation, self-owned accessibility
  (Reduce Transparency/Motion), GPU cost, you build the components. ⚠️ **Perf caveat:**
  benchmark a shader'd nav/tab bar *during an active recording session on the oldest target
  device* (BLE + 1Hz GPS + live charts already running) before committing.
- **Revisit trigger:** only pursue real Liquid Glass when it becomes a product requirement.
  Default UI is plain M3 on both platforms until then.

### 6.2 Navigation Ownership — AMENDED 2026-08-03

**§6.1's "iOS nav is native" clause is superseded. Navigation is now shared: Navigation
Compose Multiplatform (`org.jetbrains.androidx.navigation:navigation-compose`) owns the back
stack on both platforms.** Everything else in §6.1 stands — the Swift shell still holds zero
domain data, screens are still shared Compose, SKIE is still only-when-needed.

Written before the designs existed; the designs changed the calculus. Four reasons:

1. **The design system is Material by intent, not by accident.** The Figma app bar
   (`160:9069`) is an M3 *small, flat* top app bar — `titleLarge` Roboto 22/28, `onSurface`
   `#1C1B1B`, left-aligned title, Material `arrow_back`. A SwiftUI `NavigationStack` centres
   the title and offers a "‹ Back" affordance. Native chrome would fight the design, and a
   Liquid Glass bar over M3 cards reads as foreign *within a single screen*, which is exactly
   where users notice inconsistency.
2. **CMP already covers the behaviour that actually matters.** iOS back-swipe is translated
   into `popBackStack` with a native-like transition, on by default
   (`ComposeUIViewController(configure = { enableBackGesture = false })` to disable). ⚠️
   Setting a custom `enterTransition`/`exitTransition` on `NavHost` suppresses it.
3. **One composition beats N.** Native nav means one `ComposeUIViewController` per pushed
   level: a fresh Recomposer, a fresh `CompositionLocal` chain (so `LocalStrings` +
   `AircastingTheme` must be re-provided per route or `LocalStrings.current` silently falls
   back to `EnStrings`), and a fresh `ViewModelStore` per level. That last one bites: nothing
   is shared between levels, so the 3-step connection wizard (`179:11288` → `169:1571` →
   `180:11156`) needs a hand-managed Koin scope instead of a nav-graph-scoped ViewModel, and
   popping discards state that Android's `NavHost` would restore.
4. **Liquid Glass auto-adoption does not reach Compose.** Recompiling against the iOS 26 SDK
   auto-applies Liquid Glass to *system controls* only; Skia-drawn Compose gets none, and
   `.glassEffect()` can't reach inside a Compose host. So native chrome is the only way to
   get it — and per §6.1 we don't want it yet anyway.

**Structure.** Stacks that cover the shell (no bottom bar in the design) are sibling
destinations of the shell, not children of a tab:

```
ANDROID                       iOS
NavHost(root)                 SwiftUI TabView          ← tab bar only
 ├─ ShellRoute                 ├─ ComposeTab(.home) ──onOpenSettings──┐
 │   └─ tabs + AircastingNavBar│                                      │
 └─ SettingsRoute.*            └─ .fullScreenCover ───────────────────┘
                                   └─ SettingsViewController(onClose)
                                       └─ same shared settings NavHost
```

The bottom bar lives *inside* the shell destination, so it disappears on Settings for free.
On iOS the cover sits above `TabView`, which is what hides the tab bar — note a native
`NavigationStack` push would *not* have hidden it either without
`.toolbar(.hidden, for: .tabBar)`.

**Tab state.** The shell shows one tab at a time (`TabContent`'s `when`), so a tab left behind
leaves composition and loses its `rememberSaveable` state. Tab ViewModels survive (they are
scoped to the shell's back-stack entry); UI-only state — list scroll, Explore's search text —
would not — so `TabContent` wraps every tab in a `SaveableStateHolder`
(`saveableState.SaveableStateProvider(tab.name)`, 2026-12-08), which keeps each tab's
`rememberSaveable` state while it is away. State that must outlive the app process goes into
`Settings` instead (e.g. Active's section toggles).

Swift learns exactly two things: "open settings" and "settings dismissed". No per-route
bridging, so `SettingsRoute` never has to be `Hashable` in Swift.

**Known inconsistency, not yet resolved.** iOS still uses SwiftUI `TabView` with SF Symbols
(`house`, `map`, `plus.circle`, …) rather than the designed `AircastingNavBar` and its own
icons (`ic_home`, `ic_map`, …). So iOS ships different nav icons than Figma specifies, and on
an iOS 26 SDK build gets a glass tab bar under Material content. The coherent endgame is
moving iOS to the shared `AircastingNavBar` too — deliberately deferred, decide separately.

**Revisit trigger:** if native nav *feel* (UIKit pop physics, large-title collapse, Liquid
Glass) becomes a product requirement, or if a screen's CMP perf is unacceptable. The §6.1
escape hatch is unchanged — the shell already hosts native, so one screen can go native
without repricing the app.

---

### User-facing dates (*decided 2026-11-24*)

Every date the user sees follows Settings → Regional formats (`RegionalFormat.dateOrder` +
`dateSeparator`), and so does the time next to it (`use24HourClock`: only US is 12-hour,
`1:34 PM`, per CLDR; no separate 24-hour switch as legacy had — *decided 2026-11-24*). The rule:
- **Models and ViewModels carry `Instant` + `TimeZone`, never a formatted date string.**
- **Composables format through `LocalDateFormatter.current`** (`ui/format/DateFormatter.kt`),
  which `App` provides from `AppSettingsRepository.preferences`, the same way it provides
  `LocalStrings` from the language preference. Changing the setting recomposes every date; no
  ViewModel has to observe the preference.
- New date shapes go on `DateFormatter` (one place, unit-tested per region), not into ad-hoc
  `padStart` helpers. Time-only labels (graph axis and tooltip, map tooltip) follow the clock too,
  through `DateFormatter.timeWithSeconds` (`13:34:07` / `1:34:07 PM`; chart x via `chartTime`).

## 7. Decisions to Make Before Building (open questions)

These change the skeleton — resolve early:

1. ~~**UI strategy.**~~ **RESOLVED — see §6.1 and §6.2:** native SwiftUI shell + shared Compose
   screens + SKIE-when-needed; **nav shared via Navigation Compose Multiplatform on both
   platforms** (§6.2 amends §6.1's native-iOS-nav clause); Liquid Glass deferred.
2. **AB2 fate:** keep as Android-only, or drop? (No iOS SPP path.)
3. **BLE library:** hand-rolled GATT vs [Kable](https://github.com/JuulLabs/kable).
   **Lean: adopt Kable** — cross-platform scan/connect/observable-state in `commonMain`,
   removes the entire `expect/actual` GATT surface (see §3). Note whichever way you go, the
   transport seam is an **interface**, not an `expect class` (§3).
4. **DB migration:** carry Room migration history, or fresh SQLDelight baseline at current
   schema? (Depends on whether existing installs upgrade in place.)
5. **iOS background recording:** confirm Core Bluetooth background mode + state restoration
   covers the "record while backgrounded" requirement the way Android foreground services do.
6. **DI:** Koin (recommended, mature KMP) vs manual DI.

---

## 8. Suggested Bring-Up Order

Vertical slices, each provable end-to-end, lowest-risk first:

1. **Foundation:** `:core` + `:domain` (models, enums, state machine, display averaging, thresholds)
   with unit tests. No platform code — proves the shared logic compiles KMP.
2. **Persistence:** `:data:db` (SQLDelight schema + queries) on both platforms.
3. **Networking:** `:data:network` (Ktor + DTOs) + **timestamp round-trip tests** + auth/login.
4. **One device, one session:** `:ble` `GattTransport` + `AirBeamMiniV2Driver` + `:recording`
   engine → record a **V2 mobile** session end-to-end (the newest, cleanest protocol first).
5. **Broaden devices:** add `AirBeamV1BleDriver` (AB3 + Mini V1), then AB2 (if kept).
6. **Fixed sessions + sync:** backend session creation, download service, the sync
   orchestrators.
7. **Presentation:** ViewModels + dashboard/detail/graph/map on each platform.
8. **Cross-cutting:** location, connectivity-driven sync, notes/photos, mic sensor, settings,
   onboarding/auth, CSV export.

Verify each slice against the load-bearing rules in `DOMAIN_KNOWLEDGE.md` §10.

---

## 9. Traceability

Every claim here traces to the domain knowledge base and the V2 guide:
- Device/protocol facts → `DOMAIN_KNOWLEDGE.md` §1, `.claude/ble_mobile_app_guide.md`.
- Recording/measurement paths → §2–3.
- Sync flows → §4.
- Display seams → §5.
- Backend/timestamps → §6.
- Persistence/averaging → §7.
- Cross-cutting → §8.
- Load-bearing rules to preserve → §10.

Keep both docs updated as designs firm up and features change.
