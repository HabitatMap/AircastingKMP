# AirCasting — Domain Knowledge Base

> **Purpose.** Single source of truth for *what the app does* — the business/technical
> requirements — independent of platform or framework. Written to survive the Kotlin
> Multiplatform (KMP) rewrite. Organized by **capability**, not by current code.
>
> **Companion doc:** [`KMP_ARCHITECTURE.md`](./KMP_ARCHITECTURE.md) — the target module
> structure derived from this one.
>
> **Scope note.** V2 AirBeam Mini firmware/BLE protocol details are NOT repeated here —
> they live in [`.claude/ble_mobile_app_guide.md`](../.claude/ble_mobile_app_guide.md),
> which stays the source of truth for the V2 wire protocol. This doc references it.
>
> **Tag legend** (portability of each concern to KMP):
> - **KEEP** — portable pure logic → `commonMain`.
> - **PLATFORM** — needs `expect/actual` or native impl (BLE, services, filesystem, UI).
> - **CHANGE-LIKELY** — architectural swap (EventBus→Flows, Room→SQLDelight, Retrofit→Ktor, Dagger→Koin, MVC→Compose).

---

## 0. What AirCasting Is

A citizen-science air-quality app. Users connect an AirBeam sensor (or the phone mic)
over Bluetooth, **record sessions** of measurements (PM1/PM2.5/PM10, temperature,
humidity, sound level), see them live on a **graph + map + measurement table**, and
**sync** them to the AirCasting backend where they can be shared and browsed. Users can
also **follow** remote fixed sensors and watch them update.

Two session shapes, four devices, several sync transports. The whole product is the
matrix of *(device × session-type × transport)* plus the display/backend layer on top.

---

## 1. Device Matrix — the modular core

The single most important axis. Everything device-specific must sit behind one driver
abstraction so all four plug in interchangeably. Details of the V1/V2 protocols below.

| Device | Transport | Wire protocol | Sessions | Battery | Time-sync | Sync mechanism | iOS-portable? |
|--------|-----------|---------------|----------|---------|-----------|----------------|---------------|
| **AirBeam2** (non-syncable) | Classic BT **RFCOMM/SPP** (`BluetoothSocket`) | ASCII→hex framed (V1) | mobile | none | at-configure once | none | ❌ **No** — SPP has no CoreBluetooth equivalent |
| **AirBeam3** | BLE GATT (`0000ffdd`) | ASCII→hex framed (V1) | mobile + fixed | from `NN%` in notification | at-configure once | SD-card CSV over BLE | ✅ |
| **AirBeam Mini V1** | BLE GATT (`0000ffdd`) | ASCII→hex framed (V1) | mobile + fixed | dedicated char `ffe7` + `NN%` | at-configure once | Internal storage, CSV over BLE | ✅ |
| **AirBeam Mini V2** | BLE GATT (`a0e1f000`) + WiFi | Binary little-endian opcodes (V2) | mobile + fixed | Status byte[1], signed (sign = charging) | `SetTime 0x15`, initial + hourly (mobile only) | BLE stream (`StartBleSync 0x16`); firmware-side WiFi for fixed | ✅ |

Key facts:
- **AB2 is classic Bluetooth serial, not BLE.** SPP UUID `00001101-0000-1000-8000-00805F9B34FB`.
  This is Android-only; the rewrite must decide to keep it Android-gated or drop it.
- **Mini V1 vs V2 both advertise as `"airbeammini"`.** Distinguished at *connect* time by
  which GATT service the device exposes (V2 = `a0e1f000…`, V1 = `0000ffdd…`). Currently done
  via a brittle connect-then-fallback (`AirBeamMiniFallbackConnector`); the V2 guide §1 notes
  the *correct* approach is a scan-time service-UUID filter. **CHANGE-LIKELY.**
- **Discovery today is classic `BluetoothAdapter.startDiscovery()` + name matching** — there is
  no BLE `ScanFilter` / `BluetoothLeScanner` anywhere. Real BLE scanning with service-UUID
  filters is a gap the rewrite must fill. **CHANGE-LIKELY.**
- Device-type detection: `DeviceItem.getType(name)` — case-insensitive substring on the
  advertised name (`airbeam2`, `airbeam3`, `airbeammini`, `airbeam`).
- **Picking a device (legacy, 2026-10-22).** `NewSessionController.onBluetoothDeviceSelected`
  shows one "Turn on Bluetooth" screen (`TurnOnBluetoothFragment`) whenever Bluetooth is off
  **or** the Bluetooth permissions are missing; its Continue asks for `BLUETOOTH_CONNECT`
  first, then fires `ACTION_REQUEST_ENABLE` (`BluetoothRuntimePermissionManager`). No adapter
  at all → `BluetoothNotSupportedException` error. `SelectDeviceController` lists paired
  devices immediately, then runs `startDiscovery()` with **no app-side timeout** (classic
  discovery ends by itself after ~12 s); Refresh = `cancelDiscovery()` + `startDiscovery()`.
  There is no "nothing found" state. The rewrite's BLE scan has no natural end, so it time-
  boxes each scan (15 s, `ScanViewModel`) to tell "still scanning" from "nothing found".

### Device identity — what id the backend gets (*checked on hardware 2026-12-11*)

The backend's `device.mac_address` must be the **id from the advertised name**, not the BLE
address the phone sees.

- **The advertised name carries the hardware id:** `AirBeamMini:24587CACA6B4`, `Airbeam2:001896101063`.
  Legacy `DeviceItem.id` = `name.split(":", "-").last()` → `24587CACA6B4`. That is what legacy sends
  as `mac_address` (`SessionParams.AirBeamParams`, `FixedSessionUploader.buildV3Body`).
- **It is a MAC, just not the BLE one.** The Mini is an ESP32: the name holds the base (Wi-Fi) MAC,
  BLE advertises base + 2. Same Mini: name `…A6B4`, Android BLE address `24:58:7C:AC:A6:B6`.
- **It is the only id stable across platforms.** CoreBluetooth hides the MAC and gives a per-phone
  `NSUUID` that also changes on reinstall.
- **Legacy Mini `sensor_package_name` = the advertised name:** built as `AirBeamMini:$devId`
  (`AirBeamMiniV2Configurator:1139,1207`, `V2MobileMeasurementsInserter:86`). The older CSV SD-sync
  path builds `AirBeamMini-<id>` with a hyphen (`CSVMeasurementStream.sensorPackageName`). AB2/AB3 take
  it from the firmware's data line (`ResponseParser`) — shape not verified against the advertised name.
- **Legacy hardcodes `model = "AirBeamMini"`** for every fixed session (both places above) and sends
  `name = session title`, so each new session renamed the device on the backend. Legacy sends the
  device object only for **fixed** sessions; legacy mobile sessions register no device.

- **Mini V2 firmware 1.0.0 is the odd one out:** it advertises `AirBeamMini:24:58:7C:AC:A6:B6`, with
  colons and the BLE address (base + 2). Legacy `DeviceItem.normalizeName` (4.0.6) removes the colons
  and subtracts 2, giving `AirBeamMini:24587CACA6B4` like Mini V1 and V2 1.0.1. Letter case is kept.

**Rewrite (2026-12-23):** `DiscoveredAirBeam.hardwareId` (`bluetooth/HardwareId.kt`) follows the same
rule and is what sessions store and send as `mac_address`. `DeviceId` (Kable's `identifier`) is only for
connecting over BLE. Sessions recorded before this keep the old id (`24:58:7C:AC:A6:B6` on Android, a
per-phone UUID on iOS). Phone-mic sessions also send a device (`Builtin`/`BUILTIN`).
Backend side of this (rename, device list, migration): [`API_V3.md` → Devices](./API_V3.md).

### V1 protocol (AB2/AB3/Mini V1) — `HexMessagesBuilder`, `ResponseParser`
- Frame: `0xFE <configCode> <payload> 0xFF`. Config codes: BT-stream `0x01`, WiFi `0x02`,
  cellular `0x03`, UUID `0x04`, auth-token `0x05`, lat/lng `0x06`, time `0x08`, sync `0x09`,
  clear-SD `0x0a`. Payload = `asciiToHex()` → bytes. **KEEP** (pure byte/string ops).
- **Auth handshake:** write UUID msg, sleep, write auth-token msg (`Base64("$authToken:X")`).
- Response parsing: semicolon-delimited CSV → measurement. Fixed field order: value; sensor
  package; sensor name; type; short type; unit; symbol; 5 thresholds. **KEEP.**
- Measurements only stream in **mobile** mode; fixed uploads go over WiFi/cellular directly.

### V2 protocol (Mini V2) — see `.claude/ble_mobile_app_guide.md`
- Service `a0e1f000-0001-…`; 5 characteristics: Status (notify), Command (write),
  Response (notify), Measurement (indicate), Sync (indicate).
- Binary LE opcodes: ContinueSession `0x10`, DiscardSession `0x11`, StartWiFiSync `0x12`
  (legacy/dormant), NewSessionConfig `0x13`, GetSensors `0x14`, SetTime `0x15`,
  StartBleSync `0x16`.
- No auth handshake — identity is the session UUID inside the config payload.
- **Read Status on connect, don't only subscribe.** The firmware notifies Status once, about
  300 ms after the link comes up. Android service discovery plus subscribing takes longer
  (1.4 s measured on a OnePlus 7T), so the notification is missed. The firmware keeps the value
  (`set_value()`), so a READ always returns it. Legacy `AirBeamMiniV2Configurator.initialize()`
  reads it explicitly. *Rewrite (2026-12-04):* `BleAirBeamConnector.settleV2` merges one read
  with the subscription. Without the read, every connect waited out the 5 s settle timeout
  (LED blue, app still "Connecting") and started with an unknown device state.
- Coroutine `CompletableDeferred` command state machine (`WAITING_ACK`/`WAITING_READY`),
  unlike V1 fire-and-forget. Parse/build logic is **KEEP**; the Nordic transport is PLATFORM.

---

## 2. Session Model & Lifecycle

### Domain model (`data/model/Session.kt`) — **KEEP**
Aggregate root. Key fields: `uuid`, `deviceId`, `deviceType`, `type`, `name`, `tags`,
`status`, `startTime`, `endTime`, `version`, `deleted`, `followedAt`, `contribute`,
`locationless`, `indoor`, `streams`, `urlLocation`, `notes`, `averagingFrequency`,
`order`, `isExternal`, `username`, `measurementInterval`, transient `location`,
`streamingMethod`.

Enums:
- `Type`: `MOBILE(0)`, `FIXED(1)`.
- `Status`: `NEW(-1)`, `RECORDING(0)`, `FINISHED(1)`, `DISCONNECTED(2)`.
- `StreamingMethod`: `CELLULAR(0)`, `WIFI(1)` (fixed only).

1 Session → N `MeasurementStream` → N `Measurement`; 1 Session → N `Note`.

### State machine — **KEEP**
```
(create)──▶ NEW ──start──▶ RECORDING (mobile) │ FINISHED (fixed, records autonomously)
                              │
              RECORDING ──user disconnect / BLE drop──▶ DISCONNECTED
              DISCONNECTED ──reconnect success──▶ RECORDING
              RECORDING/DISCONNECTED ──stop/finish──▶ FINISHED
```
- Fixed sessions become `FINISHED` immediately on start — the AirBeam records them
  autonomously and POSTs to the backend; the phone only downloads.
- `setAppropriateStatusForStartOfRecording()` encodes the mobile→RECORDING / fixed→FINISHED
  branch. `stopRecording(date)` sets `endTime` + `FINISHED`.

### Recording lifecycle (mobile) — **KEEP** logic / **PLATFORM** services / **CHANGE-LIKELY** EventBus
1. **Connect** — UI starts a foreground service that connects BLE/BT; on success an auth
   handshake fires (`SendSessionAuth`). Connection timeout 30s.
2. **Configure** — user fills details → `StartRecordingEvent`.
3. **Start** — orchestrator sets status, inserts session in DB, posts `ConfigureSession`;
   for fixed, first creates the backend session (below). Mobile also schedules averaging +
   starts the measurement observer. *(Averaging step dropped in the rewrite — §7.)*
4. **Record** — connector writes config to device; measurements flow back to DB + UI.
5. **Disconnect** — unexpected BLE drop → `SensorDisconnectedUnexpectedlyEvent`; session →
   `DISCONNECTED`; a 2s-interval reconnect loop starts (no hard cap).
6. **Resume** — reconnect success → `RECORDING`. User can also disconnect deliberately
   (standalone mode) keeping the session.
   **Reconnect rules, exactly** (`AirBeamService.onMessageEvent(SensorDisconnectedUnexpectedlyEvent)`,
   `AirBeamReconnector`): only for a **mobile** session (fixed sessions record on the device);
   not in standalone mode; one loop at a time; every **2 s**, **no cap** — it ends on
   success, user stop/disconnect, or sync start. On success the device is **resumed, not
   reconfigured** (`reconnectMobileSession()`): AB3/Mini V1 get the mobile-mode config again;
   AB2 gets its mobile-mode message; **Mini V2 keeps running its session through the drop** —
   it gets a time sync, then `ContinueSession` if it reports `HasSavedSession`, nothing if
   `Running`; legacy logs and carries on for any other state. Re-sending a V2 session config
   would be wrong (it would be rejected or start a second session).
   In the rewrite these live in `AirBeamLink` (connection) — whether a drop means
   `DISCONNECTED` or a finished session is the recording side's call.
7. **Finish** — `StopRecordingEvent` → final averaging *(dropped in the rewrite — §7)*, delete active-session rows, status
   `FINISHED`, backend sync. All services/connectors self-tear-down.
   Before disconnecting, legacy `AirBeamConnector` sends Mini V2 `DiscardSession (0x11)`
   (`AirBeamMiniV2Configurator.discardSession`). Without it the device keeps recording the
   finished session and streams that backlog over Sync on the next connect.
   *Rewrite:* `SessionFinisher` first lets a Mini V2 finish an Active sync that is under way
   (`airbeam/03-storage-sync.md` §1), then
   `RecordingEngine.finish` → `AirBeamLink.endSession()` → `disconnect()`;
   going standalone skips `endSession`. Where 0x11 can't be sent (finish while reconnecting,
   a standalone session), `RecordingEngine` also drops device-stamped readings older than
   the session start (floored to the whole second). Found on hardware 2026-11-16: a new
   session showed the previous one's readings on its graph.

Orchestration classes (all **CHANGE-LIKELY** at the EventBus edges, logic **KEEP**):
`SessionManager` (EventBus front door) → `RecordingHandlerImpl` (lifecycle) →
`AveragingService` + `NewMeasurementEventObserver` + repositories. Connection side:
`AirBeamService` (foreground) → `AirBeamConnectorFactory` → `AirBeamConnector` subclasses.

**App killed while recording** (*2026-12-23*): the row stays `RECORDING`, so at app start, before anything
records, `InterruptedSessions.recover()` sets AirBeam mobile sessions to `DISCONNECTED` (a storage sync
imports only into those) and finishes phone-mic ones. Legacy `SessionManager.updateMobileSessions` does
the same, but ends mic sessions at the time of the restart; we use the last reading, or the start when
there is none. Fixed sessions are left alone.

### Mobile vs Fixed — key differences

| Concern | Mobile | Fixed |
|---------|--------|-------|
| Initial status | `RECORDING` | `FINISHED` (autonomous) |
| Backend session created at start | no | **yes** — `POST` returns location + session_token + sensor type IDs |
| WiFi credentials | n/a | required (written to device) |
| Measurement path | device → phone → DB | device → **backend** → phone downloads |
| Interval default | 1s | 60s |
| Location | live GPS per measurement | fixed lat/lng once |
| `followedAt` | not set | set (auto-followed) |

### Starting a fixed session — per-device rules (legacy, researched 2026-10-26)

Paths below are under legacy `app/src/main/java/pl/llp/aircasting/`.

**Wizard order.** Details → *Choose location* (**outdoor only**) → Confirm. Indoor skips the map.
(`NewSessionController.onSessionDetailsContinueClicked`)
- Before the device picker, every AirBeam method (mobile and fixed) shows *Power on your AirBeam*,
  so the device is advertising when the scan starts (legacy `connect_airbeam/TurnOnAirBeamViewMvcImpl`;
  rewrite `NewSessionStep.PowerOn`, `PowerOnScreen`). The phone mic skips it along with the device step.
  *Turn on Bluetooth* is its own step (`NewSessionStep.Bluetooth`), walked only when the radio is
  off. `NewSessionViewModel` watches the radio once an AirBeam method is picked, so the route is
  decided at Next, with no screen shown and then swapped. Turning Bluetooth on moves to power-on;
  turning it off on power-on or the picker goes back to it. The Bluetooth permission screen still
  gates those steps (read synchronously; Android's enable request needs BLUETOOTH_CONNECT).
  On iOS no `CBCentralManager` exists before that screen's Allow (`BluetoothAuthorization`), so
  the system prompt shows there, not on the method step; until iOS has asked,
  `IosBluetoothRadio.isOff` reports on (*decided 2026-12-10*).
- After the picker's Next, `NewSessionStep.Connect` shows *Connecting* → *AirBeam connected* (Next
  to Details) or *Something went wrong* (Try again = back to the picker), as legacy
  `connect_airbeam/ConnectingAirBeamFragment` / `AirBeamConnectedFragment`. The outcome is
  `RecordingViewModel.connectState`. Back from Details skips Connect and lands on the picker.
- Indoor is the default placement.
- Indoor sends the placeholder `(200, 200)` plus `time_zone`.
- Outdoor uses the map's camera target. The map starts at the current location, or New York
  `(40.7128, -74.0060)` when there is none, at zoom 13 (legacy iOS: 16), with Places autocomplete.
  (`SessionBuilder`, `Session.Location`, `ChooseLocationViewMvcImpl`)
- In the rewrite (2026-10-29), choosing Outdoor drops the pin on the phone's latest fix, or on
  New York without one (`NewSessionViewModel.setIndoor`). A pin already moved is kept.
- The pin is drawn at the map's centre. Each time the camera settles, the pin becomes the
  camera target the map SDK reports (`MapViewport.centre`), which is what legacy read on Continue.
- The map opens at zoom **16 on both platforms** (*decided 2026-12-16*), as legacy iOS
  (`HabitatMap/AirCastingiOS`: `_MapView.getStartingPoint`, used by `ChooseCustomLocationView`). Legacy
  Android opened at 13 (`ChooseLocationViewMvcImpl.DEFAULT_ZOOM`). It is the shared `ExploreMap`, given
  `startZoom = 16` (`AirBeamLocationScreen.PIN_ZOOM`).
- Picking a search suggestion, or tapping "my location", only re-centres the map and keeps the
  user's zoom. Legacy `updateMapCamera` without a zoom reuses `cameraPosition.zoom`. In the rewrite
  this is `flyToZoom = null`. Explore keeps zooming to 10 on a fly-to.

**Streaming method.** (`FixedSessionDetailsViewMvcImpl:68-97`)
- AirBeam2 and AirBeam3 get a WiFi/Cellular toggle, with WiFi as the default.
- Any Mini (V1 or V2) gets WiFi only, and the toggle is hidden.

**Wi-Fi credentials.** (`FixedSessionDetailsViewMvcImpl:265-276`, `FixedSessionDetailsController`, `Network.kt`)
- Both SSID and password are required, so open networks are rejected.
- The SSID only came from a scan list. There was no manual entry.
  - *Rewrite (2026-11-06):* Android keeps this. The SSID comes only from the scan list, which
    rescans every 30 s (the 4-per-2-min throttle).
  - A network stays listed for as long as the Details screen is open. Rows keep their place,
    and new networks join at the end.
  - Hidden networks can't be picked, as in legacy.
  - iOS can't scan, so it keeps a typed field and also offers the current network.
- The scan keeps 2.4 GHz networks only (`frequency` in whole GHz ≤ 2) and drops empty SSIDs.
- Legacy dedupe was broken: `distinct()` on a non-data class. Dedupe by SSID in the rewrite.
- *Rewrite:* iOS cannot list nearby networks (no public API). Only the current SSID can be
  read (`NEHotspotNetwork.fetchCurrent`), so manual SSID entry is required there.

**Interval.**
- Legacy fixed sessions always sent 60 s: `FIXED_SESSION_DEFAULT_INTERVAL_SECONDS`, with no UI.
- Only Mini V2 actually uses the value. It goes into bytes [17..18] of the 134-byte `0x13`
  config (`AirBeamMiniV2Configurator:862-885`).
- AB2, AB3 and Mini V1 ignore it.
- *Rewrite decision (2026-10-26):* fixed sessions have **no interval picker**. Every fixed
  session uses a hard-coded 60 s.
- *Mobile:* the wizard's picker (`SamplingInterval`) is sent only to a Mini V2, in bytes
  [17..18] of the 20-byte mobile `0x13` (`RecordingEngine.start` → `SessionConfig.Mobile.interval`).
  AB3 / Mini V1 ignore it and stream every second, so their sessions store `measurementInterval = 1 s`
  whatever was picked — legacy likewise stored the interval only on V2 sessions
  (`RecordingHandlerImpl.startRecording`).

**Tags.**
- Legacy: a plain text field split on spaces, with no suggestions.
- *Rewrite:* tags are chips (Figma 321-14808).
- A tag can't contain a space. `tag_list` is space-separated (legacy `TAGS_SEPARATOR = " "`
  in `Session.kt`), so a "multi word" tag would come back from the backend as several tags.
  In the chip field, typing a space or a comma ends the current tag and turns it into a chip
  (`NewSessionViewModel.editTagDraft`). The word still being typed counts as a tag, so Next
  never drops it.
- `POST /api/v3/fixed_sessions` has **no `tag_list`**, so tags must be set with a
  `PATCH /api/v3/fixed_sessions/{uuid}` after the create.

**Backend create happens before BLE config.** (`RecordingHandler:66-76`, `FixedSessionUploader`)
- **Mini V2:** `POST /api/v3/fixed_sessions`, flat body. `time_zone` is the phone's default
  TZ. `contribute` is always `true`. Device: `model "AirBeamMini"`, with `mac_address` set to
  the device-name id. Streams: `AirBeamMini-PM1` and `AirBeamMini-PM2.5`, both in `µg/m³`.
  - The 32-hex `session_token` becomes 16 bytes in the config.
  - The `sensor_type_id`s become the pm1/pm2.5 indices. The fallbacks are 0 and 1.
  - *Rewrite (2026-11-04, seen on hardware):* the live v3 backend answers with the names we sent
    (`AirBeamMini-PM1` → 1, `AirBeamMini-PM2.5` → 2), as legacy expects. API_V3.md documents
    canonical names (`AirBeam-PM1`, `AirBeam-PM2.5`) instead.
  - `FixedSessionStarter` therefore tries the Mini names first, then the canonical ones.
  - There is still **no 0/1 fallback**: built-in ids are 1–99, so 0/1 would label the device's
    frames as the wrong sensor. A missing id fails the start before the device is touched.
  - Legacy sends `DiscardSession 0x11` and waits for `Ready` before the fixed `0x13`
    (`AirBeamMiniV2Configurator.configure`). This wipes any unsynced session on the device, so
    Start first asks about it (`airbeam/03-storage-sync.md` decision 8, *2026-12-23*).
- **AB2, AB3, Mini V1:** deprecated `POST /api/realtime/sessions.json` (basic auth, gzipped
  `SessionParams`, includes `tag_list`). The device gets the *user* auth token, not a session
  token.
- *Rewrite decision (2026-10-26):* **every device creates its fixed session with
  `POST /api/v3/fixed_sessions`**. The deprecated realtime endpoint is not used.
- *V1 devices in the rewrite (2026-11-06):*
  - **Token.** v3 takes any `model` and any known AirBeam `sensor_name`, so AB2, AB3 and Mini V1
    register with their own `streamsFor` names. The device still gets the **user** token (legacy
    `SyncableAirBeamConfigurator.authRequest` → `mSettings.getAuthToken()`), not the
    `session_token`. V1 firmware uploads to `/api/realtime/measurements` with basic auth as the
    user.
  - **Unverified.** Those uploads should land in the v3-created session, because the realtime
    endpoint wants "an existing fixed session owned by the authenticated user". This needs a
    hardware check.
  - **PM ids.** V1 frames name their sensor, so V1 needs no `sensor_type_id`s.
  - **Zone offset.** The Wi-Fi config's zone offset is legacy `TimezoneHelper.getTimezoneOffsetInHours`:
    `rawOffset`, i.e. the standard offset **without DST**, in whole hours, truncated toward zero.
    kotlinx-datetime has no `rawOffset`, so the rewrite takes the smaller of the offsets on
    1 January and 1 July (`TimeZone.standardOffsetHours`).
  - **Cellular** goes to AB2 and AB3 only. Any other device is refused before anything is registered.

**Cellular** (*rewrite decision, 2026-10-26*): offered for AB2 and AB3 only. Mini V1 and
Mini V2 are Wi-Fi only.

**What counts as a successful start.**
- **Mini V2** (`AirBeamMiniV2Configurator:423-465,765-838`):
  - Legacy first sends `DiscardSession 0x11` and waits for `Ready`, then sends `0x13`.
  - `Ack 0x20` → keep waiting.
  - `Nack 0x05` → invalid Wi-Fi credentials.
  - `Nack 0x02` → first measurement POST failed.
  - **First `Ready 0x22` = the first measurement reached the backend = success.**
  - Later `Ready`s are per-measurement heartbeats and must be ignored.
  - Legacy waited forever. *Rewrite decision (2026-10-26):* if no first `Ready` arrives
    within **30 s**, the start has failed.
  - While it waits, the wizard shows a Configuring AirBeam screen with a spinner
    (`ConfiguringScreen`, 2026-12-07): the AirBeam already glows white for ~5 s before the first
    `Ready`, and a disabled Start button looked stuck.
  - On success: drop BLE and return Home.
- **AB2, AB3, Mini V1:** fire-and-forget writes with no acks. Success means the writes went
  out.

---

## 3. Measurement Data Flow

Three distinct paths coexist today (the rewrite should unify onto one Flow pipeline):

- **Path A — V1 mobile (AB2/AB3/Mini V1/mic):** reader parses stream → posts
  `NewMeasurementEvent` on EventBus → observer builds `Measurement` + `MeasurementStream`
  and saves to DB. Timestamp/location shared across a "set" of streams
  (`defaultNumberOfStreams`: mic/other=1, Mini=2, AB=5) so a 1s tick aligns.
- **Path B — V2 Mini mobile:** configurator writes **directly** to DB (bypasses the
  observer — `startObservingNewMeasurements` is skipped for V2), then also posts
  `NewMeasurementEvent` *only* for UI refresh. Per-record location from a tracked-locations
  buffer.
- **Path C — Fixed sessions:** device POSTs to backend autonomously; phone **downloads** via
  a 60s polling service + on card-expand.

### Measurement location stamping (mobile) — **KEEP**

Every **mobile** measurement gets a location **when it is stored** ("stamping"), never at
upload time — the v3 mobile upload frame has no "no location" value. If the phone's
location is unknown at that moment, the measurement **copies the last known location**.
The rewrite follows the newest legacy variant (`V2MobileMeasurementsInserter` +
`AirBeamMiniV2StateRepository.getClosestLocation`, used for Mini V2 and SD sync):

1. **Tracked location closest in time** to the measurement (binary search over the
   `tracked_locations` buffer) — matters for backfilled/synced records, whose timestamps are
   in the past.
2. else **last known location in this session** — the newest stored measurement of the
   session with non-null lat/lng (`MeasurementDao.lastKnownLatLng`).
3. else **the phone's last known location** (`LocationHelper.lastLocation()`).
4. else `DEFAULT_LOCATION = (40.7128, -74.0060)` (New York) — last resort, should be rare.

Special case: **maps disabled / location-less** session → every measurement gets
`FAKE_LOCATION = (200.0, 200.0)` (`Session.Location.get(location, locationless = true)`).
Path A (live V1) is the older variant: it stamps `LocationHelper.lastLocation()`, else
`DEFAULT_LOCATION`, refreshed once per full set of streams so a set shares one location.

Fixed-session measurements carry no per-measurement location (it lives on the session).

#### In the rewrite (as of 2026-10-21)

- **Live stamping** (`RecordingEngine.save`): `PhoneLocation.latest()` — the newest fix of
  continuous tracking — else `DEFAULT_LOCATION`. Steps 1–2 above are not built yet (no
  `tracked_locations` buffer, no per-session last-known lookup); they matter for the V2 backlog
  and standalone mode, not for live readings.
- **Who runs the GPS** (as of 2026-10-22). `TrackedPhoneLocation` shares one GPS session
  (`stateIn`, `WhileSubscribed`) among everyone tracking, and keeps it 5 s past the last one
  (`GpsHandOff`) so the wizard hands it to the engine without a restart:
  - **the new-session wizard** — `NewSessionViewModel` tracks for as long as it lives, as legacy
    `NewSessionController.startNewSessionWizard` started GPS when the wizard opened;
  - **the engine** — `RecordingEngine.run()` tracks while a session records over the link;
    `stop()` / `goStandalone()` cancel it.
  Platforms supply a `Flow<GeoLocation>` (`androidLocationFixes`: fused 1 s HIGH_ACCURACY, as
  legacy; `iosLocationFixes`: `CLLocationManager` with background updates). The newest fix is
  kept across GPS sessions (`latest()`, legacy step 3).
- **Location permission** (2026-11-19, gated 2026-12-04, entry prompt dropped 2026-12-07). Asked
  only where it's needed: the wizard's Allow location access screen and Home's Turn on location
  button; never on app start or on wizard entry (legacy `NewSessionController` asked on entry, but
  an unexplained system dialog was rejected in testing). For every method the wizard won't pass
  the method step without it: first a Turn on location services screen, then an Allow location
  access screen (`rememberLocationPermission`; once blocked, its button opens the app's settings).
  Fixed sessions need it too: the Wi-Fi list (Android scan results need fine location and location
  services on; iOS `NEHotspotNetwork` names the current SSID only with location permission) and the
  outdoor pin, which starts at the phone's fix. Legacy closed the wizard with
  `errors_location_services_required` on denial.
  Android's fixes end at once without permission, so `TrackedPhoneLocation` re-collects them every
  `FixesRetry` (1 s): a grant given after the wizard started tracking still starts the GPS.
- **Start waits for a real fix** (fixes the NYC gap, 2026-10-22). Confirmed in the first real
  Mini V2 run (2026-10-21): GPS registered at Start, the first fix came ~3 s later, so the first
  6 readings were stamped New York and the session's backend bounding box stretched from New York
  to Kraków. Now `RecordingViewModel.start` goes `Preparing(Locating)` → `Preparing(Configuring)`:
  it waits on `PhoneLocation.awaitFix()` — the first fix of the *running* GPS session, never one
  left from an earlier session — before configuring the device, so readings (which start right
  after configure) have a fix to copy. With the wizard's warm GPS that is usually instant.
  **Timeout `LocatingTimeout` = 10 s** (indoors): then it records anyway, from the last known fix
  or `DEFAULT_LOCATION`. Legacy had no such wait; it relied on the warm GPS plus the cached fix.
- **Still open — seed from the cached fix.** Emitting the platform's last known location when
  the GPS starts (Android `FusedLocationProviderClient.lastLocation`; iOS
  `CLLocationManager.location`) would cover the timeout case and a fresh install's first session,
  where `latest()` is still null. Not built.
- **Open question — dropping the defaults entirely.** The v3 mobile frame is fixed-layout
  (`float64` lat/lng, no "no location" value), so nulls can't be sent. Storing `null` locally
  and resolving at upload (the session's first real fix; hold rows until one exists) would
  remove `DEFAULT_LOCATION` without mutating `measurements`. A session that never gets any fix
  would still need a sentinel; `(200, 200)` is the backend's convention for indoor *fixed*
  sessions, but **it is unverified whether mobile upload accepts it** — `invalid_location`
  exists and is undocumented. Best outcome would be the backend accepting `NaN` as explicit
  "no location". Not decided; `(200, 200)` for user-chosen locationless sessions is a separate,
  still-unbuilt feature.

### Live readings off the device — **KEEP** (as implemented in the rewrite, 2026-10-20)

What `AirBeamConnection.readings` emits (`SensorReading`: sensor name, unit symbol, value,
device time or none). Sensor name + unit are the stream identity the v3 create call sends.

| Device | Source | Format | Time |
|--------|--------|--------|------|
| AB3 | notify `ffe1` temp F, `ffe3` humidity, `ffe4` PM1, `ffe5` PM2.5, `ffe6` PM10 (`AirBeam3Configurator`) | ASCII line, below | none — stamp on receipt |
| Mini V1 | notify `ffe4`, `ffe5` (`AirBeamMiniConfigurator`; its `ffe7` sends only battery `"85%"` — `AirBeamConnection.battery`, see below) | ASCII line | none |
| AB2 | RFCOMM socket, one line per reading (`AirBeam2Reader`) | ASCII line | none |
| Mini V2 | indicate `…0005` live, `…0006` sync backlog | binary LE (`ble_mobile_app_guide.md` §6) | device epoch seconds |

- **ASCII line** (`ResponseParser`): `value;package;sensor name;type;short type;unit name;
  unit symbol;T1;T2;T3;T4;T5` — 12 fields, the five thresholds integers. Anything else
  (battery text, torn line) is dropped.
- **Mini V2 names** carry no metadata on the wire; legacy uploads them as
  `AirBeamMini-PM1` / `AirBeamMini-PM2.5`, unit `µg/m³`
  (`AirBeamMiniV2Configurator.postLiveMeasurementEvents`). Keep these exact names so the
  backend streams line up with legacy-recorded sessions.
- **MTU** (Android only; iOS negotiates itself): V1 BLE devices request 517
  (`SyncableAirBeamConfigurator.MAX_MTU`) — a line doesn't fit the default 20-byte payload;
  Mini V2 requests 247 (fits a 244-byte sync chunk). A refused request is logged, not fatal.
- The V2 sync backlog flows through the same `readings` as live data, so the recording side
  has one save path (dedup on `(stream, time)` makes replays harmless).
- **Mini V2 skips one second every ~23 s — accepted, won't be addressed.** Observed in the
  first real run (2026-10-21): a regular 2 s step in both streams' timestamps, every ~23 s.
  The firmware samples slightly slower than 1 Hz and stamps whole RTC seconds, so a second
  goes unused now and then. Nothing is lost — no reading is dropped. Legacy stores the same
  device timestamps, so it has the same gaps. Don't treat a 2 s step as a gap, and don't
  "fix" it by restamping with the phone clock (that would break dedup against the sync
  backlog, which carries the same device times).

### V1 devices on real hardware (2026-10-22) — **KEEP**

Confirmed by logging every raw line on an AB3 and an AB2. The legacy app is the source of
truth for these devices; where the rewrite's own protocol code disagreed with it, legacy won.

- **Stream names and units, exactly as the firmware sends them** (5 streams on both devices):
  `<Model>-F` (`F`), `<Model>-RH` (`%`), `<Model>-PM1`, `<Model>-PM2.5`, `<Model>-PM10`
  (`µg/m³`, micro sign U+00B5), with `<Model>` = `AirBeam3` / `AirBeam2`. They match legacy's
  SD-card CSV names (`AB3CSVLineParameterHandler`: `"$deviceName-$sensor"`). The 5 lines of a
  set arrive in no fixed order. AB2 also sends a non-reading line `BC:SP=00` right after
  configure; the parser drops it.
- **AB3 mobile config needs a location.** With time → UUID → mobile mode only, the AB3
  streamed a set every ~21 s; adding the location (`0x06`) gave 1 Hz. Legacy
  (`SyncableAirBeamConfigurator.configureMobileSession`) always sends it, falling back to
  `DEFAULT_LOCATION` (`Session.Location.get`).
- **Location payload is `lng,lat`** (`HexMessagesBuilder.locationMessage`) — longitude first.
- **AB2 commands are framed `0xFE … 0xFF`, like AB3.** Legacy builds them with the same
  `HexMessagesBuilder`. The rewrite's `AirBeamProtocol.AirBeam2` (no `0xFE`, raw auth token)
  does not match legacy — don't use it. AB2 mobile in the rewrite: UUID, wait 3 s, then
  `0xFE 0x01 0xFF` → 1 Hz. On reconnect, only mobile mode (legacy `reconnectMobileSession`).
- **The auth token is not sent in mobile sessions.** `Base64("$token:X")` is an HTTP Basic
  credential, the firmware's for its *own* uploads (fixed sessions over WiFi/cellular). Legacy
  sent it for mobile too only because `NewSessionController.goToSessionDetails` posts
  `SendSessionAuth` for every AirBeam session. Hardware runs without it: AB3 and AB2 both 1 Hz.
  Also, it's the user's long-lived credential, so it shouldn't go over Bluetooth needlessly.
- **v3 `device.model`** — legacy sends none for mobile sessions; the rewrite uses the CSV
  `deviceName`s: `AirBeam3`, `AirBeam2`, `AirBeamMini`.
- **Mini V1 records as `AirBeamMini-PM1` / `AirBeamMini-PM2.5` (`µg/m³`), model `AirBeamMini`** —
    the same streams and model as Mini V2. From legacy `ABMiniCSVLineParameterHandler`
    (`deviceName = "AirBeamMini"`, `sensorName = "$deviceName-$sensor"`); config is the shared
    AB3 path (`SyncableAirBeamConfigurator`). Not yet confirmed on hardware — check the raw-line
    log on the first run.

### AirBeam Mini battery notification — **KEEP** (legacy researched 2026-12-09)

Legacy `BatteryLevelService` + `NewSessionController`; rewrite `battery/` package.

- **Which sessions:** only a **mobile** session on an **AirBeam Mini** (V1 or V2). Legacy gates
  on `DeviceItem.Type.isBatteryLevelAvailable` = `AIRBEAMMINI`. AB3 lines can carry `NN%` too,
  but legacy never showed it. Fixed sessions: never.
- **Where the level comes from:**
  - Mini V1: characteristic `0000ffe7`, ASCII `"85%"`; regex `(\d+)%` (`SyncableAirBeamReader`).
  - Mini V2: Status byte 1, signed: positive = charging, negative = not; level = `abs` of it.
    Every Status but ReadyToSync (0x03), which has no battery byte (`AirBeamMiniV2Configurator.parseStatus`).
    Firmware re-notifies `Running{battery}` after **every measurement**
    (`RustAirbeamMiniFirmware/src/ble.rs`), so the level refreshes once per interval with no
    polling. The rewrite also reads Status once on connect for an immediate value; if that
    read fails, the updates still count.
- **Rules** (`BatteryNoticePolicy`):
  - Redraw only when the level leaves the band from 3 below to 2 above the last shown one.
  - 15 % or less: text "Battery low: N%. Charge your AirBeam." The first such level alerts
    (high-importance channel, sound and vibration). The alert re-arms only above 20 %.
  - Legacy compared the first reading to 0, so a first level of 0–2 % was never shown; the
    rewrite always shows the first one.
- **Lifecycle:** up while the session records and the link is connected. Cleared on stop, on
  standalone, and while reconnecting (legacy stopped the service on
  `SensorDisconnectedUnexpectedlyEvent`). After a reconnect the rules start afresh, so a still-low
  battery alerts again; legacy restarted its service from `AirBeamMiniConfigurator.reconnectMobileSession`.
- **Android:** a notification of its own (id 102), separate from the session's foreground
  notification. **Differs from legacy (decided 2026-12-16):** the first level of a session pops up
  once, without sound or vibration, so the user learns the notification is there; later updates and
  reconnects stay quiet. Legacy never popped up a normal level, only the low alert. Android pops up
  only high-importance channels and an app can't raise an existing one, so the level channel is a
  new one, `BatteryLevelPopup` (high, soundless), and legacy's `BatteryLevel` (low) is deleted.
  The alert keeps legacy's `BatteryAlert` (high, sound and vibration). Legacy also ran it as a second foreground service; the rewrite doesn't need one,
  because `AirBeamForegroundService` already keeps the process alive.
- **iOS** — legacy iOS (`MeasurementsRecordingServices`, `NotificationsManager`; Mini V1 only,
  no V2 support): no ongoing notifications exist, so every level is posted as a banner and only
  the newest is kept. The rewrite posts every notice under one identifier, so iOS replaces the
  delivered one: level updates without sound, the low alert with it. A notification-center
  delegate lets them show while the app is in front. Legacy iOS's own rules differed slightly
  (low at `< 15`, band 2 below to 1 above, no re-alert after reconnect, nothing cleared on stop,
  permission asked at app launch); the rewrite uses the Android rules on both platforms
  (decided 2026-12-09). Legacy iOS also documents Mini V1's `ffe7` text as `"3.56V  53% Load"`.
- **Permission prompt** (`BatteryNotificationPrompt`): Start on a Mini mobile session with
  notifications off first shows "Enable notifications for AirCasting". *OK* shows the system
  prompt (Android 13+ `POST_NOTIFICATIONS`, iOS authorization) and starts once it is answered.
  On Android 12 and older it opens the app's notification settings, as legacy did. So it does on
  13+ once Android no longer shows its prompt (refused twice); the user then taps Start again.
  *Don't allow* starts the session and never asks again (legacy `notif_dialog_dismissed`).
- **Not tied to the app's push-notifications setting** (decided 2026-12-09). Legacy had no such link.

UI consumes the DB reactively: Room `LiveData` → repository projections → `SessionsObserver`
(diff engine) → dashboard cards. DB is the intended single source of truth.

---

## 4. Sync Mechanisms

Five distinct flows. Business logic (parsing, routing, dedup, progress math) is **KEEP**;
transports (BLE, WiFi-SoftAP, file I/O) are **PLATFORM**; HTTP is **CHANGE-LIKELY** (→Ktor).

1. **CSV storage sync (AB3 from its SD card, Mini V1 from internal storage).** User-launched wizard. On BLE connect, device streams
   metadata + measurement lines over BLE; `SDCardReader` state-machines the steps
   (MOBILE / FIXED_WIFI / FIXED_CELLULAR), writes per-session CSV files, a **20%-corruption
   gate** (`SDCardCSVFileChecker`) rejects bad steps, then mobile → local insert
   (only measurements newer than DB last-time), fixed → local insert + chunked backend POST
   (~1 month/chunk). Trailing backend `sync()`, then clears that storage. The wizard has an
   "unplug your AirBeam" step (V1 only; skipped on V2).
   **Rewrite spec, wire details and decisions** (all three syncable devices, Mini V1 sends only
   two steps, split lines, binary fixed upload, no averaging, no status change): see
   [`airbeam/03-storage-sync.md`](./airbeam/03-storage-sync.md).
2. **V2 reconnect-time auto-sync.** Automatic on every V2 connect: firmware streams stored
   records over the Sync characteristic. Each chunk saved to DB immediately, geolocated from
   the tracked-locations buffer. **Always validate the device session UUID** matches the app
   session before saving (see V2 guide §9).
3. **V2 manual BLE sync (`StartBleSync 0x16`) — current path.** User-initiated
   (`V2BleSyncOrchestrator`). Reroutes Sync indications into memory, streams records,
   firmware auto-clears storage after `Ready`. Progress = bytes-received vs `file_size` from
   the `ReadyToSync` status. Mobile → insert + backend sync; fixed → binary upload + refresh.
4. **V2 WiFi-SoftAP sync — dormant.** `V2SyncOrchestrator` + `V2WifiApConnector` +
   `V2SyncFileDownloader`. Joins the device's SoftAP, `GET /sync`, parses binary blocks.
   Retained but no longer invoked (BLE path replaced it). **PLATFORM** (SoftAP join has no
   clean iOS path — likely why BLE became default).
5. **Backend session sync (`sync_with_versioning`).** `SessionsSyncService`: sends local
   session versions, backend responds with `delete` / `upload` / `download` partitions;
   uploads mobile sessions, downloads remote changes. Also: periodic (60s) fixed-session
   download, one-shot followed-session download.
   **Legacy triggers** (no WorkManager, nothing scheduled): dashboard setup on app start
   (`MainController.setupDashboard`), connectivity regained (`ConnectivityReceiver`, only while
   MainActivity lives), stop recording (`RecordingHandler.stopRecording`), session delete
   (`SessionManager.deleteSession`), pull-to-refresh (`DashboardController`). Only non-recording
   sessions; a failure waits for the next trigger.
   **Rewrite:** mobile upload is split out of sync and runs live, driven by the outbox — see
   [`API_V3.md` → When the uploader runs](./API_V3.md#when-the-uploader-runs--decided-2026-10-19).

   **Own fixed sessions' measurements (legacy rule, kept in the rewrite 2026-11-24).** Legacy
   `PeriodicallyDownloadFixedSessionMeasurementsService` (every 60 s) → `DownloadMeasurementsService`
   downloads each stored fixed session's readings **since the last stored measurement, but never more
   than 24 h back** (`LastMeasurementSyncCalculator`: `max(lastMeasurementTime, endTime - 24 h)`), and
   `RemoveOldMeasurementsService` keeps only the last 1440 readings per fixed stream (24 h at one a
   minute). The rewrite (`FixedSessionsSync.syncMeasurements`) applies it when the details graph opens:
   from the stream's `synced_until` cursor (+1 ms), capped at 24 h before the newest stored reading, in
   12 h windows (the v3 endpoint's max); then deletes readings older than those 24 h by time, not count.
   A cursor rather than legacy's "last stored measurement", because the list sync stores each stream's
   newest reading alone (for the Active card), past a gap the graph hasn't fetched yet.

   **When measurements and sessions are fetched** (legacy poll-everything vs the rewrite's lazy
   policy, `sync_with_versioning` vs the proposed change feed, the backend ask): see
   [`SYNC.md`](./SYNC.md).

**Dedup differs:** V1 mobile filters `time > lastMeasurementTime`; V2 relies on the DB
unique index `(session_id, stream_id, time)` + `IGNORE`. Preserve the dedup — in the rewrite
the key is `PRIMARY KEY (stream_id, time)` (see rule #5).

---

## 5. Display

UI pattern today: hand-rolled **MVC/ViewMvc + Controller** (not MVVM-per-screen), with a few
real `ViewModel`s. `LiveData` + greenrobot EventBus glue. Entire layer **CHANGE-LIKELY** →
shared ViewModels + Compose Multiplatform.

### Dashboard — 4 tabs (`SessionsTab`)
`FOLLOWING(0)`, `MOBILE_ACTIVE(1)`, `MOBILE_DORMANT(2)`, `FIXED(3)`. Each = Fragment → list
ViewMvc → RecyclerView → session card → `SessionPresenter`, driven by a Controller + a DB
observer. Pull-to-refresh triggers backend sync. Cards reorderable.
**Rewrite (2026-11-23):** `MOBILE_DORMANT` → My Data → **Past Sessions** (finished MOBILE rows,
phone mic included); `MOBILE_ACTIVE` → Active tab; `FOLLOWING` → My Data → Favorites (not built).
Rules: [`design/MY_DATA_SCREEN.md`](./design/MY_DATA_SCREEN.md).

### `SessionPresenter` — **KEEP** (the prime portable presentation state)
Pure state model (no Android imports): holds session + selected stream + thresholds +
expanded/loading + chart data. Encodes per-tab display rules, stream-selection algorithm
(saved → PM2.5 → first by type), threshold resolution, classification helpers. This becomes
the core of a shared ViewModel.

### Session detail view
Graph + map + measurement table + statistics + HLU threshold slider + notes. Observes the
session; loads full history for the selected stream, last-1 for others. Note markers on the
graph/map.

**Details map** (*decided 2026-11-17*, Figma `599:12567` / full screen `609:13153`):
- **Mobile session = a path + a dot per reading**, coloured by level, newest on top. Legacy
  `MapContainer.drawSession` draws a blue polyline through the stream's located measurements and
  one marker for the latest; the redesign dots every reading. Rows without a location, and the
  `Session.FAKE_LOCATION` placeholder `(200, 200)`, are skipped (`selectSessionStreamTrack`).
- **Fixed station / fixed session = one dot** at the station's location (Explore `latitude`/
  `longitude`, or the session row), coloured by the newest reading. No map when indoor.
- **Camera fits the track's bounds, never past zoom 16** (legacy `animateCameraToMobileSession` +
  `DEFAULT_ZOOM`); fixed = centred at 16 (`map/FitCamera.kt`).
- **Mobile track map** (*decided 2026-11-20*): pans and zooms **inline and full screen alike**
  (the details column stops scrolling while it shows, or it would steal vertical drags).
  - **Active session** — default view is centred on the **newest point** (= the user's location)
    and zoomed out until the whole track fits (`fitCamera(centre = …)`); it's re-framed on every
    reading, so the map follows the user. A pan/zoom freezes the camera where the user left it;
    the **Centre button** (bottom-right) returns to the default view and resumes following.
    If the user **changed the zoom** (not just panned), Centre keeps it: the map then follows the
    newest point at that zoom instead of re-fitting the track. Leaving details forgets it.
    Legacy `MapContainer`: default = centre on the last measurement at the current zoom;
    `locate()` → `MapController.locateRequested` centres on the phone's last fix at zoom 16.
  - **Finished session** (past session from My Data, *confirmed 2026-12-10*): default view frames
    the whole path and every dot (`fitCamera` over the track, 32 dp padding, capped at zoom 16);
    no Centre button (`TrackMap(live = false)`). A pan/zoom is kept through screen off/on,
    backgrounding, the Graph/Notes tabs and full screen; leaving details returns to the default
    view next time.
  - The user's camera lives in `SessionMapViewModel` (per stream), so it survives the graph tab,
    the full-screen toggle, screen off and backgrounding, and resets when details are left.
    Not persisted across process death.
- **Fixed station map: inline static, full screen interactive**; the station pill is pinned to
  its location (`Modifier.centredOn`), so it follows pans and zooms.
- **Rendering** (spike `spike/map-dot-rendering`): every dot and the path are drawn by one shared
  Compose Canvas over a plain Google map (`PlatformMap`, expect/actual), positioned by our own
  Web-Mercator transform — native markers can't hold a full session. Dots are drawn oldest →
  newest (consecutive same-level dots batched into one `drawPoints`); per 4 dp screen cell (a
  quarter of a dot) only the newest is drawn. The path is drawn only for segments not wholly
  beyond one edge of the view, skipping vertices within half a line width (4 dp) of the last
  drawn one. Overlaps match the web frontend (`StreamMarkers.tsx`): one dot per location,
  the newest; stacked oldest → newest; a click hits the topmost dot. The Canvas is clipped to the
  map's bounds.
- **Tap a dot (full-screen session map) → tooltip** with the reading's time and value (Figma
  `609:13295`). Time is `HH:mm:ss` (US `h:mm:ss AM` — Regional format clock) on the session's wall clock, same formatter as the graph's
  marker (Figma shows `HH:mm`, but 1-second mobile readings need the seconds). The map reports
  the tap; `hitTest` picks the newest dot whose 8 dp disk covers the tap (the one drawn on top),
  else the nearest within 16 dp, newest wins on a tie. Tapping the bubble
  or empty map closes it.

**Own session details — stats and graph window** (*checked 2026-11-14*, stats *decided 2026-12-02*):
- **Avg. · Min. · Max. cover the graph's visible window**, not the whole session (*decided
  2026-12-02*), for every own session on Active and My Data: mobile and fixed, live and finished.
  Explore stations keep the server's NOW · MIN. 24H · MAX. 24H. Only readings on screen count, edges
  included (`windowStats`, `ui/chart/WindowStats.kt`); the chart reports them as the view pans and
  zooms (`MeasurementChart(onVisibleStats)`). On the Map tab of a mobile session they cover the
  track dots inside the map's view instead (`viewportStats`, `map/ViewportStats.kt`;
  `TrackMap(onVisibleStats)`), updated as the map pans and zooms (*decided 2026-12-02*). The Notes
  tab and a fixed session's one-dot map keep the last seen; the full-screen map reports nothing (no
  header there). Legacy had no map-driven stats. Dashes until a reading is in view. Now = the newest reading, shown only while live. Values
  rounded to whole numbers, like the server rounds Explore station values. This also gives own
  *fixed* sessions their Avg. · Min. · Max.: the server sends no aggregate, but the graph has the
  readings. Legacy differed: `StatisticsContainer` computed Avg / Peak over the selected span
  (`measurementsValuesForSpan`), all measurements when none was set.
- **Graph = the whole session, not 24 h.** Legacy `GraphDataGenerator` takes all of the session's
  measurements and averages them down to ~1000 entries. The rewrite passes every point; the chart
  decimates the visible window (LTTB, `ChartWindow.kt`) instead of averaging. Contrast: Explore
  stations show the 24 h ending at their newest point (`last24h`).
- **Opens on the card's chip.** Legacy passes the selected sensor into session details; the rewrite's
  `SessionDetailsRoute(uuid, sensorName)` carries the Active card's selected stream, falling back to
  the first stream.

### Graph — **MPAndroidChart `v3.1.0`** (PLATFORM rendering)
Mini card chart + full-screen detail graph with pinch-zoom/pan, colored **target zones**
(threshold bands), note markers, midnight limit lines. Data shaping (`GraphDataGenerator`,
`ChartData`, averaging *(read-side only — §7)*, date formatting, note hit-testing) is **KEEP**; the `LineChart`/
`CombinedChart` rendering + gestures are **PLATFORM**.

### Map — **Google Maps** + **Places** (PLATFORM rendering)
Mobile path as a colored polyline + last-measurement marker; fixed = single marker; note
markers; a custom **grid heatmap** (`AircastingHeatmap` — averages measurements per grid
square, draws colored polygons, recomputed on zoom/pan). Grid/averaging + bounding-box math
= **KEEP**; GoogleMap rendering = **PLATFORM** iOS = Google Maps iOS SDK (same as legacy iOS).
Style: legacy res/raw/map_style / map_dark_style, picked by dark theme (ContextExtensions.setMapTypeToNormalWithStyle). Shared as explore/MapStyle.kt.

### Threshold coloring — **KEEP**
`MeasurementColor` + `Measurement.getLevel(threshold)`: 5 bands from `SensorThreshold`
(veryLow…veryHigh) → 6 `Level`s (EXTREMELY_LOW … EXTREMELY_HIGH). Return semantic level from
shared code; map level→color in the UI layer.

### Search / follow remote sessions
`SearchFollowViewModel` (real MVVM, **KEEP** logic): query active fixed sessions in a
geographic region, download session+streams+measurements, trim to last 24h, apply user
thresholds, persist locally on follow. Place search = Google Places (**PLATFORM**).

### Explore map — rewrite rules (*decided 2026-10-22*)
Replaces the legacy per-sensor `/api/fixed/active/sessions.json` search with the server-clustered
`GET /api/v3/explore/map` (`API_V3.md` → *Explore map*).
- **Fixed sessions + government stations only** — mobile sessions never appear on Explore.
- **Colours come from the user's own thresholds** (local `sensor_thresholds`), never from the server —
  the user will be able to edit them in the app, and the map must follow. The endpoint returns a bare
  `value` with no thresholds anyway. Same idea as legacy `SearchFollowViewModel.follow()`, which
  overwrote a followed session's stream thresholds with the user's saved ones
  (`setSessionThresholdsAccordingToUserSettings`). Lookup key = the station's one sensor for the
  selected type: that stream's own `sensor_name` from the response (*2026-11-05*; was a client-side
  copy of the BE catalogue). Unit label = the stream's `unit_symbol`.
- **Clusters are coloured** (*decided 2026-12-07*, like the web map) by their `value` (members' mean,
  only with exactly one type selected). A cluster has no `sensor_name`, so the key is the selected
  type's **threshold family**, one per filter chip: `MeasurementType.thresholdSensor`
  (PM → `AirBeam-PM2.5`, NO2 → `Government-NO2`, Ozone → `Government-Ozone`, Temperature →
  `AirBeam-F`, Humidity → `AirBeam-RH`). It isn't a per-source split: `threshold_sets` already aliases
  `Government-PM2.5` to `AirBeam-PM2.5`, so every PM station and cluster shares one threshold.
  `DefaultThresholdsTest.everyMeasurementTypeHasAClusterThreshold` fails if a family has no default.
  The cluster callout's unit comes from `MeasurementType.unitSymbol` for the same reason (no stream on
  a cluster); interaction in `design/EXPLORE_SCREEN.md` → *Cluster tap*.
- **Temperature is Fahrenheit on the wire.** Celsius is a UI-only setting, converted at display time
  (legacy `Settings.isCelsiusScaleEnabled` + `TemperatureConverter`, which also converts the HLU
  threshold bounds). Thresholds are stored in °F.
- Server default thresholds (`GET /api/thresholds/{sensor}?unit_symbol=`, read 2026-10-22), used by
  legacy to seed `sensor_thresholds` lazily from stream payloads:
  `AirBeam-PM1`/`AirBeam-PM2.5` 0·9·35·55·150 · `Government-PM2.5` 0·12·35·55·150 ·
  `AirBeam-PM10` 0·20·50·100·200 · `Government-NO2` 0·53·100·360·649 ·
  `Government-Ozone` 0·59·75·95·115 · `AirBeam-F` 15·45·75·105·135 · `AirBeam-RH` 0·25·50·75·100.
  **Superseded 2026-10-30 by `GET /api/v3/threshold_sets`** (`API_V3.md`): the server says to read
  the defaults from there and not hardcode them. Same values, except `Government-PM2.5` is now an
  alias of `AirBeam-PM2.5`, so 0·9·35·55·150 and not 0·12·…. Thresholds are keyed by canonical
  name; resolve raw model spellings (`AirBeamMini-PM1`) through its `aliases`.
- **Starts centred on the user**, zoom 10 (legacy `SearchLocationResultFragment.onMapReady` →
    `newLatLngZoom(location, 10f)`, used there for the searched place). Location via Home's
    `LocationProvider`, looked up once per `ExploreViewModel`. No permission / no fix → stays on the
    contiguous-US default; Explore never asks for permission itself.
- **Keeps its camera** (*2026-11-06*): `ExploreViewModel` holds the last idle `MapViewport` (incl. the
    SDK-reported centre) and a re-created map — back from station details, or a tab switch — reopens
    there and skips the start-centre jump. Lives as long as the VM (Shell back-stack entry), not on disk.
- place search uses a session token per keystroke run + fetch (billing), and no lookup for a blank query

### Explore session details — times shown in the station's wall clock (*checked 2026-11-02*)
Someone else's station (Explore, legacy "external"/followed session) shows its times in the
**station's local time**, not the viewer's: a New York station reads 08:00 to a user in Warsaw.
Intentional, and the same in all three places:
- **Legacy app:** external sessions parse and format every BE time as UTC — `Chart.setTimesAndUnit`,
  `SessionViewMvcImpl.bindSessionDetails`, `ExternalSessionChartDataCalculator.UTCTimeStampsSetter`,
  `DownloadMeasurementsService.beTimeZone(isExternal)` (`if (isExternal) UTC else default`).
- **BE** (`HabitatMap/AirCasting` @ `fc74251`): the `Web app:` stream endpoints send **local-as-UTC**
  epochs — the station's wall clock packed as a UTC epoch (`Utils.to_local_as_utc`,
  `StationMeasurementsSerializer`). AirBeam stores the device's wall clock in
  `fixed_measurements.time` (no zone) next to the real instant in `time_with_time_zone`.
- **Web app:** Highcharts with `useUTC: true` (per the `Utils` comment), so it shows the station's clock.

Rewrite rules:
- **Graph axis/tooltip times: format as UTC, never convert to the device zone.** That gives the
  station's wall clock, as legacy does.
- **"N min ago" needs a real instant**, so it comes from the map's / `/explore/stations`'
  `last_measurement.time` (true UTC), never from the stream endpoints.
- **Graph data from `/api/v3/explore/stations/{uuid}/measurements`** (*2026-11-05*, supersedes the
  `fixed_streams`/`station_streams` plan). It returns **true UTC**, so the client shifts each point
  by the station's `time_zone` offset *at that instant* (`TimeZone.offsetAt`) into local-as-UTC — the
  chart then keeps formatting x as UTC, per the rule above. Window bounds are true UTC too, so no
  east-of-UTC cut-off. (`fixed_measurements` / `station_measurements` still take local-as-UTC bounds —
  `StationMeasurements::IndexInteractor` / `from_local_as_utc` — if ever used for longer ranges.)
- **The graph shows 24 h, anchored on the newest measurement, not on "now".** Legacy
  `SearchFollowViewModel.getStreamsWithMeasurementsFromResponse` keeps points `>= newest − 24 h`
  (`lastMeasurementTimeMinus24Hours`) from a count-limited fetch (`measurements_limit` =
  `MEASUREMENTS_IN_HOUR * 24`). Here: anchor = the stream's `last_measurement.time`; two 12 h windows
  (endpoint max) back from it. A station that went quiet still shows its last 24 h; a stream that
  never reported (`last_measurement: null`) shows an empty graph with no request.
  It **opens on the full 24 h** (*decided 2026-12-16*), so nobody has to zoom out to see the day.
  Own fixed sessions do too (`FIXED_INITIAL_VISIBLE_SECONDS`); own mobile ones open on the last 8 h
  (`INITIAL_VISIBLE_SECONDS`).
- Local-as-UTC is ambiguous at DST changes (an hour repeats in autumn, one is skipped in spring);
  the BE accepts this (`Utils.from_local_as_utc` comment). Expect a duplicate/missing hour on the axis.

### Session actions
Per-tab action bottom sheets: edit (rename/relocate), delete (per-stream or all),
share (link or CSV file), follow/unfollow, threshold alerts. Follow/unfollow is
**client-side only** (no backend endpoint) — `SessionFollower` sets `followedAt`, copies
measurements into the active-session table, adjusts a followed count.

**Threshold alerts** (legacy `CreateThresholdAlertBottomSheetViewModel`, `ThresholdAlertRepository`;
rewrite `alerts/`, *2026-12-03*; moved to v3 with *below* alerts *2026-12-11*). The **server** checks and
emails; the app only reads and replaces the user's alerts, online, nothing stored locally. Rules:
- One card per stream: on/off, then a **below** and an **above** value (new in v3; legacy had above only),
  each optional and with its own frequency **Hourly (1) or Daily (24)** — hours on the wire, a cooldown
  between emails. Any other value from the server reads as Daily (legacy `ThresholdAlertFrequency.build`).
  On with both blank, a typed non-number, or below ≥ above (the server refuses it) can't be saved.
- Save is **one PUT of the full set** (`API_V3.md` → Threshold alerts), all or nothing, so a failed save
  keeps the edits for another try. Alerts the server has on streams the screen doesn't show are sent back
  unchanged, since anything left out is deleted. An unchanged form sends nothing.
- No `timezone_offset` any more (legacy sent the phone's UTC offset; v3 dropped it).
- Offered on live fixed AirBeam sessions and, since 2026-12-11, **government stations**
  (`/api/v3/stations/{uuid}/threshold_alerts`). Legacy mapped PurpleAir/OpenAQ sensor names to `PM2.5`/`O3`
  for gov; v3 takes the `Government-<type>` stream names Explore's station details already carry, so no
  mapping.
- Legacy converted a °C input to °F for temperature streams. The rewrite doesn't apply the temperature-unit
  setting anywhere yet, so the value is typed in the stream's own unit. Revisit when °C display lands.

---

## 6. Backend API

Stack: **OkHttp + Retrofit + Gson** (→ Ktor + kotlinx.serialization, **CHANGE-LIKELY**).
Base URL default `https://aircasting.org`, overridable (URL + port) via settings; **always
force-upgraded to HTTPS** (prevents OkHttp POST→GET downgrade on 301). Base URL/port
**preserved on logout**.

Auth: legacy sends HTTP **Basic** — `Base64("$authToken:X")`; the rewrite sends `Bearer $authToken`
(backend accepts both on the endpoints we use). Token from `GET /api/user.json`, stored in
`SharedPreferences` (plaintext — **PLATFORM**, should upgrade to Keychain/EncryptedSharedPrefs).
V2 fixed measurement upload uses a **per-session `Bearer` token** (not the user token).

Interceptors: auth-header (**KEEP**), offline short-circuit synthetic-503
(`NetworkConnectionInterceptor` — **PLATFORM**), logging.

### Endpoints (method | path | purpose)
| Method | Path | Purpose |
|---|---|---|
| GET | `/api/user.json` | Login / fetch current user (returns auth token) |
| GET | `/api/user/sessions/empty.json?uuid=[&stream_measurements=true]` | Download session (opt. with measurements, mobile) |
| GET | `/api/realtime/sync_measurements.json?uuid=&last_measurement_sync=` | Download fixed measurements since cursor |
| GET | `/api/sessions/export_by_uuid.json?email=&uuid=` | Email CSV export |
| GET | `/api/fixed/active/sessions.json?q=` | Search fixed sessions in a region |
| GET | `/api/fixed/sessions/{id}.json?sensor_name=&measurements_limit=` | Single stream of a fixed session |
| GET | `/api/fixed/sessions/{id}/streams.json?measurements_limit=` | Fixed session detail w/ streams |
| GET | `/api/fixed/threshold_alerts` | List threshold alerts |
| POST | `/api/sessions` | Create mobile session (gzip+b64 params, photos) |
| POST | `/api/realtime/sessions.json` | Create fixed session (V1) |
| POST | `/api/v3/fixed_sessions` | Create fixed session (V3 / Mini V2) — returns session_token |
| POST | `/api/realtime/measurements` | Upload fixed measurements (CSV-sync path, gzip) |
| POST | `/api/v3/fixed_sessions/{uuid}/measurements` | Upload fixed measurements (**V2 binary**, Bearer token) |
| POST | `/api/user/sessions/sync_with_versioning.json` | Version-based session sync (delete/upload/download) |
| POST | `/api/user.json` | Create account |
| POST | `/api/user/sessions/update_session.json` | Update session metadata |
| POST | `/users/password.json` | Forgot/reset password |
| POST | `/api/user/settings` | Update user settings (dormant-stream alert) |
| POST | `/api/fixed/threshold_alerts` | Create threshold alert |
| POST | `/api/user/delete_account_send_code` + `/confirm` | Two-step account deletion |
| DELETE | `/api/fixed/threshold_alerts/{id}` | Delete threshold alert |

Serialization quirks (**KEEP** but re-implement): gzip+Base64-wrapped `data`/`session`
string fields with `compression=true` sibling flag (session create, CSV-measurement upload);
plain-JSON-string `data` for sync/update; V2 binary uploads are manual big-endian ByteBuffer.
Search DTOs use `@SerializedName(alternate=…)` → kotlinx `@JsonNames`.

### ⚠️ Timestamp / timezone convention — HIGH-RISK, **KEEP exactly**
Backend stores `*_local` times and measurement times as **wall-clock numerals with a literal
`"Z"` that is NOT real UTC** (`skip_time_zone_conversion` + `TimeToLocalInUTC`). App rules:
- **Uploads:** format in the **phone-local TZ** so numerals match.
- **Downloads/parsing:** pick TZ per session — outdoor/mapped → phone-local (≈ geo TZ);
  **indoor/locationless fixed on Mini V2 (version ≥ 3 / has session_token) → UTC**; older
  devices → local numerals. `beTimeZone(isIndoor)` is the canonical helper.
- V2 binary uploads send **real Unix epoch seconds**; backend applies `to_local_as_utc`.
- Mobile sessions unaffected.
Reproduce byte-for-byte with kotlinx-datetime. See V2 guide §8a for the full detail.

---

## 7. Data Model & Persistence

Store: **Room, DB version 38**, `fallbackToDestructiveMigration()` (→ SQLDelight,
**CHANGE-LIKELY**). Domain models in `data/model` are **KEEP** (drop Android `Location`/`LatLng`
couplings, `Date`→`kotlinx.datetime`).

### Tables
| Table | Notable |
|---|---|
| `sessions` | all session fields incl. `session_token`, `fixed_pm1_index`, `fixed_pm25_index`, `measurement_interval` (v37), `averaging_frequency`, `session_order` |
| `measurement_streams` | FK→sessions CASCADE; 5 threshold cols + `deleted` |
| `measurements` | FK→streams; carries `session_id`; **unique `(session_id, measurement_stream_id, time)`** (v36); `averaging_frequency` |
| `active_sessions_measurements` | rolling live buffer (max = 10h of rows); unique `(session_id, stream_id, time)` |
| `sensor_thresholds` | global per-`sensor_name` thresholds |
| `notes` | FK→sessions CASCADE; incl. `photo_location` |
| `tracked_locations` | flat lat/long/time buffer (v38) |

Notable migrations: v34_35 (session_token + fixed indices, V2 fixed support),
v35_36 (dedup + unique measurements index), v36_37 (`measurement_interval`),
v37_38 (`tracked_locations`). Missing 29_30 & 32_33 hops rely on destructive fallback.

### Repositories — **KEEP** as interfaces (only `MeasurementsRepository` is one today)
Sessions, Measurements, MeasurementStreams, ActiveSessionMeasurements, Thresholds, Notes.
`ExpandedCardsRepository` is SharedPreferences-backed (not DB) → multiplatform-settings.

### Averaging — ⛔ **DROPPED as storage mutation; display-only in the rewrite**

> **Decision (2026-10-15).** The rewrite **never averages, down-samples, or deletes stored
> measurements.** Every measurement received from the device (live or sync) or downloaded is
> kept at native resolution, exactly as recorded. Averaging exists **only on the read side**:
> the UI (graph, map, heatmap, stats) buckets raw rows into windows when it renders.
>
> Why: the legacy in-place averaging was lossy and irreversible, needed scheduling during
> recording, and caused real data loss (the sparse-interval bug that wiped whole sessions —
> V2 guide, "Sparse-interval averaging gotcha"). Storage is cheap (1s × 5 streams × 24h ≈
> 432k rows/day — trivial for SQLite); lost data is not.
>
> Consequences for the rewrite:
> - No `AveragingService`, no averaging scheduler, no `averaging_frequency` column — the
>   recording engine just saves.
> - The **native-interval gate (old rule #4) is moot** — there's nothing destructive to guard.
>   `measurement_interval` is still stored on the session: display bucketing uses it to avoid
>   choosing a window finer than the native rate, and to tell gaps from sparse sampling.
> - Read-side averaging must be **cheap on large streams** — bucket in SQL
>   (`GROUP BY time / window`) or over a time-bounded query, not by loading a 10h session
>   into memory per frame.
> - **Uploads send raw measurements.** The backend gets full resolution (the legacy app could
>   upload already-averaged rows for long sessions). Expect more v3 upload batches
>   (mobile cap: 3000 frames/batch).
>
> The window values below remain a reasonable *display* default; the mutation described
> after them is legacy behavior, kept here for reference only.

`AveragingWindow`: `ZERO(1s)`, `FIRST(5s)`, `SECOND(60s)`. `TimeThreshold`: FIRST=2h, SECOND=9h.
*Legacy:* session > 2h → 5s averages; > 9h → 60s averages. Down-samples in place (mutates
`measurements` rows, sets `averaging_frequency`, deletes the rest). **Native-interval gate:**
if `session.measurementInterval >= window.value`, averaging is skipped (prevents wiping
sparse V2 data — the reason the v37 column exists). See V2 guide §5D.

### Thresholds
Stored globally per sensor, created lazily from a stream's own threshold fields on first
sight. Initial values come from backend payloads, or hardcoded in the V2 configurator for
Mini V2 mobile. Level banding lives in `Measurement.getLevel`.

**Rewrite (*decided 2026-10-22*):** `sensor_thresholds` is **seeded with defaults at DB creation**
(unlabeled `INSERT` in `SensorThreshold.sq` → runs in `AppDatabase.Schema.create()`), so colour
coding always has a reference point; the user later edits them (sliders → `insertOrReplaceThreshold`).
Values = server defaults (*Explore map* above); `Phone Microphone` 20·60·70·80·100 from legacy
`MicrophoneReader` (server agrees). Seeded keys = every name in `streamsFor(device)` + every Explore
catalogue sensor (`API_V3.md` → *Explore map*); `DefaultThresholdsTest` fails if a new sensor lands without a default.
Existing installs only get new defaults via a `.sqm` migration.

**Key (*decided 2026-11-04*):** per family. Overrides are keyed by the canonical `threshold_sets`
name, and `Thresholds.forSensor` resolves any model spelling through `aliases`, so a slider edit on
`AirBeamMini-PM2.5` also recolours `AirBeam3-PM2.5` and Explore's `AirBeam-PM2.5`.

**Slider (*legacy `HLUSlider`/`HLUDialog`*):** the track spans veryLow..veryHigh; only low/medium/high
are draggable, and the ends are edited as numbers in the Thresholds sheet. Saved on release
(`onStopTrackingTouch`), not on every move. Order is strict, `min < low < medium < high < max`
(`HLUDialog.validate`); the slider clamps a dragged bound one unit inside its neighbours
(`SensorThreshold.moveBound`). Temperature bounds are shown in °C when the Celsius setting is on
(`TemperatureConverter`); the rewrite doesn't do that yet.

**Thresholds sheet (*legacy `HLUDialog`*):** all five bounds as whole numbers; Save only if
`min < low < medium < high < max` (`invalidBounds`: blank/non-integer fields, and the upper field of an
out-of-order pair, are flagged after the first failed Save). "Reset to default" drops the override
only once confirmed: Reset refills the fields with the server default and **keeps the sheet open**;
nothing is stored until Save (product choice; legacy `resetToDefaultsClicked` deletes and closes at
once). A Save whose values equal the default deletes the override
(`ThresholdsRepository.resetToDefault`) rather than storing a copy, so the sensor keeps following the
server default, as after a legacy reset.
Legacy also clipped the graph's y-axis to exactly veryLow..veryHigh (`GraphContainer.updateValueAxis`),
which is what makes the sheet's "readings below Min or above Max are hidden" true; the rewrite's
`yRange` still extends to the highest reading.

**Refresh (*decided 2026-11-04*):** on every app start (`initKoin` → `ThresholdDefaultsSync`)
`GET /api/v3/threshold_sets` replaces `threshold_defaults` + `threshold_aliases` wholesale in one
transaction; `threshold_overrides` is never touched. Failure → keep what's stored (bundled seed on
first offline launch). Server floats are rounded to the integer columns.

---

## 8. Cross-Cutting Concerns

- **DI:** Dagger 2 (+ AssistedInject), two-tier: `AppComponent` (singleton) →
  `UserDependentComponent` (`@UserSessionScope`, created at login). → **Koin**, **CHANGE-LIKELY**.
- **Permissions** (`PermissionsManager`): location (coarse/fine/background), record-audio,
  bluetooth (scan/connect S+), camera, nearby-wifi (V2 SoftAP). **PLATFORM**.
- **Location** (`LocationHelper`): FusedLocationProvider singleton, 1s HIGH_ACCURACY, emits
  `LocationChanged`; attaches coords to measurements/notes. **PLATFORM** (iOS CoreLocation).
  Legacy lifecycle: `start()` when the new-session wizard or a map opens, `stop()` only in
  `MainActivity.onDestroy` — so after the first wizard GPS ran for the rest of the app's
  life. Background access via `ACCESS_BACKGROUND_LOCATION` ("Allow all the time").
  **Rewrite:** GPS runs only while a session records (§3 "In the rewrite"). Background
  access comes from the foreground service's `location` type
  (`foregroundServiceType="connectedDevice|location"` + `FOREGROUND_SERVICE_LOCATION`) —
  no background-location permission. The type is requested only when fine location is
  granted, because Android 14 throws otherwise. iOS: `location` in `UIBackgroundModes` plus
  `allowsBackgroundLocationUpdates` — the two must ship together, or setting the property
  crashes. Verified on a OnePlus 7T (Android 12L): fixes continued with the app in the
  background, the screen off, and the phone in forced deep Doze.
- **Connectivity** (`ConnectivityReceiver`): on-connect triggers backend sync; **suppresses
  auto-sync while a V2 SoftAP sync is in progress**. **PLATFORM**.
- **Background execution:** foreground **Services** only — **no WorkManager**. Sync is
  opportunistic (connectivity + on-resume), not scheduled. Services own the connection so
  recording survives backgrounding. **PLATFORM** (iOS = background modes / state restoration).
- **Event bus:** greenrobot EventBus is the de-facto async glue everywhere → shared
  `SharedFlow`/`Channel`. **CHANGE-LIKELY.**
- **Settings** (`Settings` over one `SharedPreferences` file): auth token, profile/email,
  onboarding flag, backend URL/port, + user toggles (dark theme, keep-screen-on, 24h format,
  Celsius, crowd-map, dormant-stream alert [also synced to backend], maps-disabled,
  satellite, mic calibration). Clean wrapper seam → multiplatform-settings. **CHANGE-LIKELY.**
- **Signed-in user** — legacy `Settings.login()` stores `profile_name`, `email` and
  `auth_token` together, from the sign-in/sign-up response; screens read them locally (Settings
  header, "is this my session" in `SearchFollowViewModel` compares `session.username` with
  `profile_name`, crash reporting registers the email — the rewrite does not, see `docs/DIAGNOSTICS.md`). Legacy `Settings.logout()` wipes **every**
  key except `backend_url`/`backend_port`, so it also resets all user toggles.
  **Rewrite** (`data/auth/AuthSession.kt`, *decided 2026-10-28*): `StoredAuthSession` keeps
  the token and the `AccountProfile` under the same three legacy key names, as one
  `AuthState.SignedIn(token, profile)`. Sign-out removes only those three keys, so app
  preferences survive it (a deliberate change from legacy). Sign-out does clear the DB, like legacy:
  every session and the threshold overrides, after uploading pending work (*decided 2026-12-11*; see
  `docs/SYNC.md` §3). `profile` is null only for a token
  written by an earlier rewrite build; Account fetches it then. Account shows the stored
  profile at once and revalidates with `GET /api/user.json` on every resume; a failed refresh
  keeps the stored profile. A profile response is stored only if the session still holds the
  token the request was sent with, so a late response can't land after sign-out or in another
  account's session.
  ⚠️ **Upgrade from legacy:** same `applicationId` (`pl.llp.aircasting`), but legacy prefs live
  in the `"preferences"` file and the rewrite's in `"aircasting_settings"`, so an update from
  the legacy app signs the user out unless a migration copies the keys over (same key names,
  so it's a straight copy). No migration exists yet.
- **Auth token lifetime** (backend `HabitatMap/AirCasting`, checked 2026-10-28): the token is
  **permanent**. `User#ensure_authentication_token` generates it once, when blank; Devise's
  `:timeoutable` is off; no endpoint or web form can write it (`Api::UpdateUserAccount::PERMITTED`,
  `configure_permitted_parameters`, pinned by `spec/requests/web_account_token_spec.rb`).
  The reason is load-bearing: AirBeams keep the token in EEPROM and can't refresh it, so a
  changed token would stop every device uploading. A password change does not rotate it, and
  signing out in the app is local only — the backend is never told. So the app never refreshes
  a token and a 401 is never "the token aged out". It means the account no longer exists
  (deleted on the web or another device) or the token belongs to a different server.
- **401 handling.** Legacy shows an "Unauthorized" message (`ResponseHandler`) and stays signed
  in on a dead token. **Rewrite** follows `API_V3.md` ("re-authenticate"): a 401 on
  `GET /api/user.json` ends the session (`NetworkAccountRepository.profile()` throws
  `SessionExpired`; Account navigates back). Only that endpoint — a 401 is also how sign-in
  rejects a wrong password and how `delete_account_confirm` rejects a wrong code, so a global
  "401 ⇒ sign out" handler would sign users out for a typo. As with profile updates, the session
  ends only if it still holds the token the request was sent with.
- **Navigation/auth/onboarding:** imperative Activity/Fragment + Wizard navigators (no
  Jetpack nav graph). Launcher routes onboarding/login/dashboard. **CHANGE-LIKELY** → KMP nav.
- **CSV export:** legacy `ShareSessionBottomSheet` → for a session with a location, `ExportSessionEvent` →
  `ExportSessionService` → `GET /api/sessions/export_by_uuid.json?email&uuid` (the server emails the CSV;
  toast `exported_session_service_success`; any refusal → `SessionUploadPendingError`). Only a
  **locationless** session (never uploaded) gets a local zipped CSV (`CSVHelper`, OpenCSV) shared via
  `ACTION_SEND`. Email checked with `isValidEmail` (`Patterns.EMAIL_ADDRESS`).
  **Rewrite** (*2026-12-01*): server email export only — no locationless sessions exist; see
  `design/MY_DATA_SCREEN.md` → *Card ⋯ menu* → Export.
- **Notes with photos:** note model carries lat/lng + `photo_location`; camera via ImagePicker,
  EXIF rotate/compress. Model/repo/API **KEEP**; capture **PLATFORM**.
  Rewrite (*2026-11-26*, Figma `2174:10249`) — `notes` table, `LocalNoteRepository`, `SessionNotesViewModel`:
  - **Mobile sessions only** (the API is `/mobile_sessions/{uuid}/notes`). Adding only while the
    session is live; edit and delete on live and finished sessions alike (legacy
    `SessionDetailsViewController.noteMarkerClicked` → `EditNoteBottomSheet` on any session, then
    `SessionManager.editNote`/`deleteNote`, which re-sync a finished session). v3 has per-note PATCH/DELETE,
    so a finished session's changes go up through the notes outbox: no re-create, no second `/finish`.
  - **Pinned to a reading** (legacy `AddNoteBottomSheet`): the note takes the time **and** position of the
    session's newest reading that has a location, across all streams — so it sits on a real point of
    the graph and the track. No located reading yet → nothing stored, "can't be added yet" (legacy
    `NotesNoLocationError`). Legacy took the date from the last *averaged* reading; we don't average.
  - Text is trimmed and must not be empty (legacy `notes_description_empty_error`).
  - `number` (legacy: last + 1 on the phone) is server-allocated in v3 and not stored locally.
  - **Photo** (legacy camera-only + EXIF rotate/compress): `rememberPhotoCapture` (expect/actual) →
    upright JPEG, long edge ≤ 1200 px, quality 80 (server keeps 600 px; v3 cap 5 MB). Android:
    `TakePicture` into a `FileProvider` uri (`<applicationId>.notephotos`, androidApp manifest, no CAMERA
    permission), gallery picker if no camera app. iOS: `UIImagePickerController` (camera; photo library
    on the simulator), `NSCameraUsageDescription` in Info.plist. Stored as a BLOB on the note row (lists
    read only `has_photo`); sent base64 in the create.
- **Microphone dB sensor:** phone mic as a sensor — 44.1kHz PCM → dB via `SignalPower` +
  `CalibrationHelper`, emits `NewMeasurementEvent` 1/s, thresholds 20/60/70/80/100. Math
-  Rewrite (decided 2026-11-10): MicrophoneRecorder — stream Phone Microphone / dB, device_id "Builtin", device.model "Phone Microphone" (v3 requires one; legacy sent none). One reading per wall-clock second: the first block of each new second (legacy MicrophoneReader.isSecondTheSame), dbFs + offset (equals legacy CalibrationHelper). The first second after the mic opens is dropped (2026-12-04): its blocks are near-silent while the mic settles (~5 dB at the default offset); legacy hid that by reading 0.5 s blocks (AudioReader, block = SAMPLE_RATE / 2), ours are 100 ms. The calibration sheet shows the same once-a-second, warmed-up reading. One mic session at a time (legacy isMicrophoneSessionAlreadyRecording). Android: its own microphone|location foreground service.

**KEEP**; `AudioRecord`/foreground service **PLATFORM** (iOS AVAudioEngine).

---

## 9. Current Third-Party Dependencies (what the rewrite replaces)

| Concern | Current | KMP target |
|---|---|---|
| BLE | Nordic `no.nordicsemi.android:ble` | `expect/actual` GATT (Nordic on Android, CoreBluetooth on iOS) or a KMP BLE lib (e.g. Kable) |
| Classic BT (AB2) | `android.bluetooth` RFCOMM | Android-only or drop |
| HTTP | OkHttp + Retrofit | Ktor (OkHttp/Darwin engines) |
| JSON | Gson | kotlinx.serialization |
| DB | Room | SQLDelight |
| DI | Dagger 2 | Koin |
| Events | greenrobot EventBus | Kotlin Flow / SharedFlow |
| Async | kotlinx-coroutines | same (shared) |
| Charts | MPAndroidChart | per-platform (Compose chart / Swift Charts) |
| Maps | Google Maps + Places | per-platform (Maps SDK / MapKit) |
| Reactive UI | LiveData | StateFlow |
| UI | XML + ViewMvc/MVC (+ kotlinx.synthetic, deprecated) | Compose Multiplatform + shared ViewModels |
| CSV | OpenCSV | shared CSV writer |
| Images | Glide, ImagePicker | per-platform |
| Prefs | SharedPreferences | multiplatform-settings |

---

## 10. Load-Bearing Rules (do not lose these in the rewrite)

1. **Timestamp wall-clock-as-UTC convention** (§6) — indoor-Mini-V2 → UTC else local; V2
   binary → epoch. Getting this wrong offsets every graph. (V2 guide §8a.)
2. **HTTPS force-upgrade + port 80→443** in base-URL construction.
3. **V2 sync UUID validation** — discard sync chunks whose device session UUID ≠ app session.
4. **Raw measurements are never averaged, down-sampled, or deleted in storage** — averaging is
   display-only (§7). *Supersedes the legacy "averaging native-interval gate" rule, which only
   existed to limit damage from in-place averaging.*
5. **Measurements dedup on `(stream, time)`** — the V2 dedup strategy, and the backend's own v3
   rule. Legacy index was `(session_id, stream_id, time)`; the rewrite uses
   `PRIMARY KEY (stream_id, time)` + `INSERT OR IGNORE` (`session_id` was redundant). There is
   no separate active-session buffer table — one `measurements` table, one write path.
6. **Backend URL/port preserved on logout.**
7. **Two measurement "drain" flags for V2 finish-while-syncing** (V2 guide §9).
8. **V2→V1 fallback disconnect-path guards** — keep the service/EventBus alive across the
   failed V2 leg (V2 guide §9, Nordic disconnect hazard).
9. **Mobile measurements are stamped with a location at insert, falling back to the last
   known location** (§3 "Measurement location stamping"). A stored mobile measurement never
   has a null location.
10. **The app uploads mobile measurements only.** Fixed-session measurements are uploaded by
    the AirBeam itself (with `session_token`); the app downloads them. Single exception:
    **storage sync** (AB3, Mini V1, Mini V2) uploads fixed measurements read off the device
    (legacy `SDCardUploadFixedMeasurementsService` / `V2FixedMeasurementsUploader`); the rewrite
    sends them to the v3 binary endpoint with the user token — see
    [`airbeam/03-storage-sync.md`](./airbeam/03-storage-sync.md).
