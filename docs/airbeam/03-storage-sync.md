# AirBeam Communication — Feature 3: Storage sync ("Recover & sync data")

> **What this is.** The spec and plan for pulling the measurements an AirBeam stored while no
> phone was connected — AirBeam3 (SD card) and Mini V1 (internal storage), both V1 protocol, and Mini V2 (flash, V2
> protocol) — into the app and the backend. Wire facts come from the legacy app
> (`HabitatMap/AircastingAndroid`, read 2026-12-01) and firmware notes; decisions are dated.
>
> **Siblings:** [`01-connecting.md`](./01-connecting.md) (the link this runs over),
> [`../ble_mobile_app_guide.md`](../ble_mobile_app_guide.md) (V2 byte layouts, §C-BLE
> `StartBleSync`), [`../API_V3.md`](../API_V3.md) (binary upload), [`../DOMAIN_KNOWLEDGE.md`](../DOMAIN_KNOWLEDGE.md)
> §4 item 1 and §10.
>
> Legacy paths below are under `app/src/main/java/pl/llp/aircasting/`; `AS/` =
> `util/helpers/sensor/airbeamSyncable/`.

---

## 1. Goal and entry points

The user picks an AirBeam; the app downloads everything it stored, saves mobile data to the
local DB (and from there the upload outbox), uploads fixed data to the backend, and — only once
all of that succeeded — the device's storage is cleared.

**Entry points (rewrite, decided 2026-12-03/04):**
- **Record tab → "Recover & sync data"** card on `RecordStartScreen` (Figma *Air-Casting app
  re-design*, node `20:6090`: "Import stored sessions from your AirBeam 3 or AirBeam Mini
  device"). Navigates to `StorageSyncRoute`.
- **Settings → AirBeam management → "Sync AirBeam storage"** (`SettingsAirBeamsScreen`, which
  replaced that section's placeholder), opening the same wizard.

- **Active tab → "Finish & sync now"** on a card that lost its AirBeam (`CardState.ConnectionLost`).
  `RecordingEngine.goStandalone(uuid)` first takes that session off the link (without it the wizard
  stops at `Busy`: the engine still counts a reconnecting session as recording), then the same
  wizard opens as `StorageSyncRoute(finishing = uuid)`. A successful sync finishes that session
  (decision 3a).

- **Active tab → "Finish recording"** on a Mini V2 is *not* a storage sync (*2026-12-25*). It ends with `0x11`,
  which wipes what Active sync hasn't replayed yet: on hardware 53 of 54 minutes, 3 s after a reconnect. So
  `SessionFinisher` first waits for the Active sync to go quiet: `RecordingEngine.activeSync`, no replayed reading
  saved for 3 s (legacy's `activeSyncDrainingFlow` rule), counted from the reconnect. Otherwise it finishes at once.
  A dialog shows after 1 s if more than about a second of replay is left; its percent is an estimate from how far
  back the replay has got. "Discard & finish" sends `0x11` right away, as legacy. If the link drops meanwhile the
  session stays open and keeps reconnecting; legacy finishes and wipes.
  Legacy `SyncAndFinishV2SessionDialog` sends `0x16` here. **Don't:** see "`0x16` on a running session" in §4.

Legacy's Let's Begin "Sync storage" tile is *not* carried over (the Record card replaces it).

---

## 2. Decisions (2026-12-03)

1. **Fixed measurements always go to `POST /api/v3/fixed_sessions/{uuid}/measurements`**, for
   every device, with **`Bearer <user_token>`** (the spec: "AirBeam: `Bearer <session_token>`
   … Mobile app: `Bearer <user_token>`"). Legacy's `/api/realtime/measurements` (gzip+Base64
   JSON) is deprecated and not used.
2. **V1 wall-clock timestamps** (`MM/dd/yyyy HH:mm:ss`, phone-local at configure time) are read
   in the **session's stored `timeZone`**, falling back to the phone's zone for a session we
   don't have, and converted to a real `Instant` — the same instant live V1 readings get from
   `clock.now()`.
3. **Sync never changes a session's status.** No finishing, no `markMobileFinished` (legacy V2
   did that). Mobile data still lands only in `DISCONNECTED` sessions (legacy rule).
   *Open:* an unknown mobile UUID — legacy creates "Imported from AirBeam storage"
   (`DISCONNECTED`); creating is not changing a status, so the plan keeps it unless told otherwise.

   **3a (2026-12-21).** Decision 3 covers the Record and Settings entries. "Finish & sync now" on an
   Active card finishes *that* session once the sync is done: `FINISHED`, end time = its last
   measurement, or now if it has none (legacy `SessionFinisher`, called by `SDCardSyncService`). Not
   on a failed download, and not on `KeptCorrupted`: storage is kept for a retry, which can only
   import into a `DISCONNECTED` session. Legacy V2 finished *every* synced mobile session; we finish
   only the card's.
4. **No averaging on import** (load-bearing rule #4). Legacy averaged AB3 SD imports into 5 s /
   60 s windows (`SDCardSessionFileHandlerMobile`, ≤2 h → 1 s, ≤9 h → 5 s, else 60 s).
5. **No temp CSV files.** Legacy wrote `sync/{mobile,fixed}/<uuid>.csv` and checked them
   afterwards. The rewrite streams parsed records into the DB as they arrive — safe to retry,
   because rows dedup on `(stream, time)` — and the corruption gate decides only whether
   storage gets cleared.
6. **Wake lock for the whole sync** (a sync can run many minutes): Android `PARTIAL_WAKE_LOCK`
   with a safety timeout (legacy: 20 min) inside the existing foreground host; iOS has no wake
   lock — `isIdleTimerDisabled` while the wizard shows, plus the `bluetooth-central` background
   mode.
7. **Mini V2 shows an estimate** before and during the sync (§5.3).
8. **A session a Mini V2 still holds is checked against the account** (*2026-12-23*, `SavedSessionCheck`),
   on Start (mobile and fixed) and before a sync. Legacy never checks the owner.
   - **Mobile and `FINISHED` on this phone** → can't be synced (the importer takes only `DISCONNECTED`
     sessions): deleted with `DiscardSession 0x11`, without asking.
   - **On this phone otherwise** → Start asks (legacy `SyncBeforeNewV2SessionDialog`): sync first, or discard and
     start. A failed sync starts nothing. The sync wizard just syncs it.
   - **Not on this phone, and both `GET /{mobile,fixed}_sessions/{uuid}` answer 404** → not the
     user's: deleted with `DiscardSession 0x11`, without asking.
   - **On the account but not on this phone, or the server can't be asked** (offline, signed out) →
     never deleted silently. Start offers only discard or cancel; the wizard stops and keeps the
     storage, because readings of an unknown session are dropped and the V2 then wipes itself.
   - `has_measurements = 0` → nothing to lose: Start discards it without asking (legacy).
   - Only for `HasSavedSession`. A V2 still `Running` reports no such state (legacy too).

---

## 3. V1 protocol — AirBeam3 and Mini V1 (`0000ffdd`)

Legacy: `AS/configurator/SyncableAirBeamConfigurator.kt`, `AS/sync/SDCardReader.kt`.

| Characteristic | Role |
|---|---|
| `0000ffde` | config **write** *and* sync metadata **notify** (same UUID) |
| `0000ffdf` | sync measurement lines, **notify** |

Notifications, not indications. Legacy enables notify on `ffdf` then `ffde`, 500 ms apart, then
requests MTU 517 and high connection priority.

**Trigger:** write `FE 09 FF` to `ffde` (`AirBeamProtocol.Standard.startSyncCommand()`).

**Metadata on `ffde`** (UTF-8 text):
- A **step header** — text before the first `:` contains `Count`; the count is the trimmed text
  after the last `:`. Labels: `BLE Entry Count: N` → **mobile**, `WiFi Entry Count: N` →
  **fixed Wi-Fi**, `Cell Entry Count: N` → **fixed cellular**.
  - **AirBeam3** (`AirBeam3.ino`) sends all three.
  - **Mini V1** sends only `BLE` and `WiFi` — no `Cell Entry Count`, no `/Cell.csv`
    (firmware, confirmed 2026-12-03).
  - **AB3 also sends `Burst Entry Count: N`** (firmware, 2026-12-07). Legacy didn't know it: its
    step counter ran out after three headers, so burst lines landed in the previous step's file.
    The rewrite **ignores a file with an unknown label** — no records, no gate tally.
    **Burst data is not imported** (decided 2026-12-08).
  - So the rewrite maps the step **by label**, not by arrival order as legacy did.
  - Each header arrives ~1 s before that file's `ffdf` stream.
- `SD_SYNC_FINISH` — the download is over.
- `SD_DELETE_FINISH` — answer to a clear; legacy never waits for it during sync.

**Lines on `ffdf`** (firmware `SDCard.cpp` `readFile()`, AB3 and Mini V1, read 2026-12-07):
- Lines are stored with `\n`; `readFile()` reads each with `readBytesUntil('\n', …, 129)` and
  appends `"\r\n"`. **Every line ends in `\r\n` on the wire.**
- **4 lines per notification** (`strcpy` + 3× `strcat` into a 517-byte buffer), so each
  notification **starts at a line start and ends with `\r\n`**.
- The last batch of a file is padded with 1–3 **empty** `\r\n` lines (no `file.available()`
  check between the four reads) — skip empty lines.
- **A line never continues into the next notification.** What looked like a "split" is MTU
  truncation: if the negotiated `MTU − 3` is smaller than the batch, Bluedroid silently drops the
  end of the notification, terminator included. So the rewrite parses **each notification on
  its own** (split on `\n`, strip `\r`, drop empties) — joining across notifications would glue
  the cut fragment onto the next good line and lose two lines instead of one. A cut line is
  corrupt and counts toward the gate; a cut Mini V1 UUID line (not 36 chars) is corrupt too and
  its data lines stay corrupt until the next UUID line, so they never land in a bogus session.
- **MTU:** both firmwares call `setMTU(517)`. A 4-line AB3 batch is ~440–480 bytes, Mini V1
  ~120–140. Android requests 517 on connect (`BleAirBeamConnector`, `V1_MTU`). ⚠️ **iOS can't
  request an MTU** — CoreBluetooth negotiates it (often 185 on iPhones). If it's below ~483, every
  AB3 batch is cut, ~1 line in 4 is lost (25 % > 20 %), and the gate fails every AB3 sync on that
  phone. *Check in P2:* log the negotiated MTU on iOS with an AB3; Mini V1 fits either way.

Header and lines arrive on two characteristics: the transport must feed both into **one ordered
stream**. Kable funnels every characteristic change through one shared flow, but each `observe`
is its own collector, so two observations can still swap messages that arrive close together.
Left alone, `SD_SYNC_FINISH` could overtake the last lines — they'd be dropped *without* counting
as corrupt, the gate would pass and the clear would lose them. So the transport **holds every
`ffde` message back 250 ms** (`MARKER_LAG` in `BleAirBeamConnector`): lines sent before a header
or the end marker get in first, and a header still leads its own lines, which follow ~1 s later.

### Line formats

**AirBeam3** — 13 comma-separated fields (`AB3CSVLineParameterHandler`):

```
0 index, 1 session uuid, 2 date MM/dd/yyyy, 3 time HH:mm:ss, 4 lat, 5 lng,
6 F, 7 C, 8 K, 9 RH, 10 PM1, 11 PM2.5, 12 PM10
767,e2c2e5b0-…,01/06/2023,11:19:37,50.0582475,19.9261414,73,23,296,50,0,0,0
```

Streams `AirBeam3-F` (F), `AirBeam3-RH` (%), `AirBeam3-PM1`/`PM2.5`/`PM10` (µg/m³) — the names
`StreamCatalog` already uses. C and K are ignored. Lat/lng come from the line.

**Mini V1** — the session UUID on a line of its own, then 4-field lines
(`ABMiniCSVLineParameterHandler`, `ABMiniSDCardFileService`):

```
d90ce4d3-…
09/15/2023,09:52:48,11,11        date, time, PM1, PM2.5
```

Streams `AirBeamMini-PM1` / `AirBeamMini-PM2.5` (µg/m³). No location in the line.

A value that isn't a number drops only that value (legacy).

### Corruption gate (`SDCardCSVFileChecker`)

A line is corrupt when its field count is wrong (AB3 ≠ 13, Mini data line ≠ 4). A **step fails
when its corrupt lines exceed 20 % of the count the firmware reported for it**
(`corrupted > count × (1 − 0.8)`); a step reporting 0 never fails. Any failed step → error
"download was corrupted", **storage is not cleared**.

### Clear

Write `FE 0A FF` to `ffde` (`clearMemoryCommand()`), only after the gate passed **and** every
fixed upload succeeded. *Legacy cleared even when fixed uploads failed* — losing that data; the
rewrite doesn't.

---

## 4. V2 protocol — Mini V2 (`a0e1f000`)

Full byte layouts: [`ble_mobile_app_guide.md` §C-BLE](../ble_mobile_app_guide.md). Legacy:
`AS/sync/v2/V2BleSyncOrchestrator.kt`, `AirBeamMiniV2Configurator`.

1. On connect the device reports `HasSavedSession` with the **session UUID** and **`file_size`**
   (already parsed by `AirBeamProtocol.MiniV2.StatusNotification`, dropped by
   `DeviceReportedState` today).
2. Write `0x16` (StartBleSync) → `Ack 0x20` → Status `ReadyToSync 0x03` + `file_size u64 LE`.
3. Sync characteristic indications: `[count u8][2 B pad][count × (ts u32 LE epoch s, pm1 u16 LE,
   pm25 u16 LE)]`, up to 30 records each.
4. `Ready 0x22` → done; **firmware wipes its storage itself**. `Nack 0x06` → failed, data kept.

**After a session ends, the next 1 s session often records nothing** (hardware, *2026-12-25*; firmware 1.0.1
source). `0x13` gets its `Ack` and `Ready` as usual, but the status stays `Idle` and no reading comes. It doesn't
matter whether `0x11` or `0x16` ended the previous session, or how long the app keeps the link afterwards.

- **Likely cause, from the source:** ending a session makes the firmware send the particle sensor both
  `CMD_SLEEP` (`sensor_thread.rs`, old session) and `CMD_WAKE` (`pre_warm()`, next session) from two threads, in
  no fixed order. If the sleep wins, the next session waits for a sleeping sensor.
- **Interval matters:** a 5 s session sends `CMD_WAKE` again after its first read; a 1 s one doesn't since
  firmware `7a4c6a8`. By the source, 1 min has the same gap as 1 s (not tried).
- **Measured, no restart in between:** 1 s after a session that recorded: 3 of 4 mute. 1 s after a mute one: 4 of 4
  mute. 5 s after a mute one: 2 of 2 recorded, one only after 8 s.
- **Gets it going again:** switching the AirBeam off and on, or a 5 s session. The fix belongs in the firmware.

**`0x16` on a running session** delivers everything stored, but the firmware also queues the command and runs it
again once idle: `ReadyToSync` → `Ready` → `Idle` → `ReadyToSync`. "Finish recording" doesn't send it (§1);
"Finish & sync now" asks the user to restart the AirBeam first, so it meets a saved session. Without the restart the
app doesn't know which session the readings belong to and drops them: not supported, on purpose (*2026-12-25*).

**Mobile vs fixed** is the local session's type (no step on V2). Session unknown locally →
legacy dropped the records.

**Fixed V2 data must be persisted locally before `Ready`** (the `fixed_upload_queue` table,
§5.2), because the device wipes itself at `Ready` and a failed upload would otherwise lose it.
Legacy buffered in memory and lost it on failure.

Legacy risks not to copy: `sendStartBleSyncAndAwaitDone` had no timeout, and a mid-sync drop
could leave it waiting forever.

Transport (P2): while a download runs, Sync indications go to it, not to `readings` (outside a
download they're the reconnect backlog of a running session). `Ready` is held back 250 ms like
V1's `ffde` messages, so the last chunks land before it — legacy's `POST_READY_DRAIN_MS`, for the
same reason. `HasSavedSession` firmware older than `3990cf22` sends 19 bytes with no `file_size`:
it reads as 0, and the estimate is skipped.

---

## 5. App-side rules

### 5.1 Mobile (`SDCardMobileSessionsProcessor`, `V2MobileMeasurementsInserter`)
Rewrite: `recording/storage/MobileStorageImporter` (P3), one instance per sync.
- Session `DISCONNECTED` → insert readings **newer than the stream's last stored one**, taken
  once when the sync first reaches the session. Why the filter and not just `(stream, time)`
  dedup: the live readings got the phone's clock, the stored ones the AirBeam's, so the same
  moment can land a second or two apart — without the filter the overlap would be stored twice.
  **V1 only** (*2026-12-24*). A Mini V2 stamps live and stored readings with the same clock, so
  `(stream, time)` dedups them, and it replays the **newest first**: after a partial Active sync the filter
  would drop everything older.
  Legacy dropped the filter for the V2 too (`a76d43451`). For V1 it means a storage sync doesn't fill gaps between
  live readings: intentional (*confirmed 2026-12-25*).
- Session `RECORDING` / `FINISHED` → skip.
- Session unknown → see decision 3. *P3 skips it (logged); creating it is still open* — it
  would also need the server-side create the upload loop does for recorded sessions.
- Insert with `insertRecorded` so the rows enter the upload outbox.
- Location: AB3 from the line; Mini V1/V2 → the session's last known location → the phone's →
  `DEFAULT_LOCATION`. (Legacy V2 used the closest tracked location in time; the
  `tracked_locations` buffer isn't built yet.)

### 5.2 Fixed
Rewrite (P3): `recording/storage/FixedStorageImporter` queues every fixed reading, V1 and V2, in
`fixed_upload_queue` (`FixedUploadQueue.sq`: session uuid, sensor name, time, value; PK on the first
three, no FK). `data/network/upload/FixedStorageUploader.uploadAll()` drains it and returns one
`FixedUploadResult` per session. Fixed data is never written to `measurements`: those rows mirror
the server (`FixedSession.sq`), and the next fixed sync fetches the uploaded backlog. Because the
queue is durable, nothing is lost when the upload fails after the AirBeam's storage is gone (V2
wipes itself at `Ready`); the next sync's `uploadAll()` retries it.
- V1 wall clock → the session's zone if the session is on this phone, else the phone's
  (decision 2). Every session is queued, known here or not: the server decides. (Legacy stored
  locally only sessions it had.)
- Upload to the binary endpoint (decision 1): `AB BA`, `u16 BE` count, per frame `ts u32 BE` +
  `sensor_type_id u8` + `value f32 BE`, XOR byte. **≤ 6000 frames / 54 005 bytes** per request;
  `503` → resend after `Retry-After`; resends are free. A failed request leaves the
  rest queued (`Failed`) and the other sessions still go; honouring `Retry-After` is P4's.
- `sensor_type_id` per stream: always `GET /api/v3/fixed_sessions/{uuid}` →
  `streams[].sensor_type_id`. The local `measurement_streams.sensor_type_id` is always null for
  fixed sessions (`FixedSessionsSync` writes none), so it isn't consulted. Readings of a stream
  without one stay queued → `Unsendable`.
- ⚠️ **Open (backend):** the spec says `sensor_type_id` "is `null` on a session created before
  this API group existed" — AB3 fixed sessions created by the legacy app can't be addressed.
  Built-in ids are "1–99 and globally stable", but whether the server accepts them for an old
  stream is unconfirmed. Until settled: if one of this sync's sessions couldn't
  upload, say so and don't clear.
- `404 session_not_found` on the lookup → the session's queued readings are **dropped** with a
  warning (legacy dropped them too) → `NotOnServer`. Trade-off: signed in to the wrong account,
  that data is gone from the queue — though a V1 AirBeam still has it unless P4 clears.
- Silently dropped by the server (still `200`): frames after `finished_at`, frames before
  2020-01-01, frames > 24 h ahead.

### 5.3 Mini V2 estimate (`AirbeamSyncingController.calculateEstimatedSyncTimeSeconds`)
```
bytesPerMeasurement = 8.4 if (mobile session && interval < 60 s) else 12.0
measurements        = ceil(fileSize / bytesPerMeasurement)
indications         = ceil(measurements / 30)
seconds             = max(1, ceil(indications × 0.12))      // 0 when fileSize ≤ 0
```
Ask the user to confirm when the estimate is **> 30 s** (`V2SyncConfirmationRequestedEvent`).
Progress during the transfer: each chunk counts `5 + 8 × records` bytes against `file_size`,
shown as 0–99 % until `Ready`, then 100 %.

---

## 6. Wizard (rewrite)

Reuses the new-session wizard's screens where they fit:

Power on / restart AirBeam (`PowerOnScreen`) → pick device (`DevicePickerScreen`) → connect
(`ConnectScreen`) → *(V2, estimate > 30 s)* confirm → Syncing (V1: step + lines n/N; V2: % +
ETA) → Done → *(V1 only)* Unplug your AirBeam.

Legacy's "Refreshing sessions" step (`sync_with_versioning`) is dropped — the rewrite doesn't use
that endpoint ([`SYNC.md` §2](../SYNC.md)).

Sync is refused while a session is recording over the link; a link drop during sync is a
failure (no reconnect: no mobile session is configured), never a hang — V1 gets an idle timeout.

**Rewrite (P5):** `navigation/StorageSyncRoute` + `record/StorageSyncViewModel` (steps `SyncStep`:
Busy, Bluetooth, PowerOn, Device, Connect, Confirm, Syncing) + `record/StorageSyncScreens`. The power-on,
picker and connect screens are the new-session wizard's, with a `progress` parameter. The
recording check runs on entry **and** again right before connecting: `AirBeamLink.connect`
replaces the app's one link, which would end a running session. Leaving the wizard cancels a
running sync; the syncer still releases the wake lock and disconnects, and clears nothing.
With the phone's Bluetooth off the wizard shows the new-session wizard's Bluetooth step first, and
returns to it if Bluetooth goes off before the sync starts (*2026-12-22*).

---

## 7. Implementation phases

| Phase | What | Where |
|---|---|---|
| **P1** | Pure logic, test-first: `V1StorageParser`, `CorruptionGate`, `FixedMeasurementPayload`, `V2SyncEstimate` | `commonMain` `bluetooth/storage/`, `data/network/upload/` |
| **P2** | `AirBeamConnection.downloadStorage()` / `clearStorage()`; V1 notify on `ffde`+`ffdf`, one ordered stream, idle timeout; V2 `0x16`, Sync chunks routed away from `readings`, timeouts; expose V2 saved-session UUID + file size | `bluetooth/transport/ble/` |
| **P3** | Importer: mobile rules §5.1, fixed upload §5.2 | `commonMain` + SQLDelight + Ktor |
| **P4** | `StorageSyncer` orchestrator: connect → download+import → gate → upload → clear → disconnect; `StateFlow<SyncState>`; clear only when every `FixedUploadResult` allows it | `commonMain` |
| **P5** | Wizard, Record card + Settings entry, `KeepAwake` (expect/actual), foreground host | `record/`, `settings/`, `androidMain`/`iosMain` |
| **P6** | Keep this doc current | `docs/` |

### Download contract (P2)

`AirBeamConnection.downloadStorage(): Flow<StorageEvent>` is cold (each collection is a new
download) and always ends with **one** `Finished` or `Failed(reason)` — failures are values, as
with `connect`. V1 yields `StepStarted` / `Record` / `Corrupt`; V2 yields `SizeReported` and
`Readings`. The pure core is `toStorageEvents` (`bluetooth/storage/StorageDownload.kt`):
- end marker (`SD_SYNC_FINISH`, V2 `Ready`) → `Finished`; V2 `Nack` → `Failed(Rejected)`;
- no packet for **30 s** (idle, restarted by every packet) → `Failed(Timeout)` — our choice,
  matching legacy V2's 30 s wait for `ReadyToSync`;
- packets stop without an end marker (link drop, failed write) → `Failed(LinkLost)`;
- AirBeam2 → `Failed(Unsupported)`.

`clearStorage()` writes `FE 0A FF` for V1 (doesn't wait for `SD_DELETE_FINISH`, as legacy) and is
a no-op `true` for V2, which wiped itself at `Ready`. `DeviceReportedState.HasSavedSession` now
carries the session UUID and `file_size`. Each connect logs the negotiated MTU (`BleConnection`
tag) — the iOS check from §3.

### Orchestrator (P4)

`recording/storage/StorageSyncer.sync(finishing)`, one instance per wizard (Koin `factory`), state in
`StateFlow<SyncState>`:
1. Refuse when the link isn't `Connected` (`NotConnected`) or a session records
   (`SessionRecording`).
2. `KeepAwake.acquire()` + `BackgroundSessionHost.start()` (Android: the AirBeam foreground
   service, which mirrors the link and stops when it goes idle).
3. Collect `AirBeamLink.downloadStorage()`: V1 records go to `MobileStorageImporter` or
   `FixedStorageImporter` by `StorageStep.isFixed`; V2 readings by the **local** type of the
   `HasSavedSession` uuid, which decision 8 made sure is on this phone. Progress: V1 step + lines n/N; V2 % + remaining estimate.
4. `Failed` download → `SyncState.Failed`, nothing cleared.
5. `FixedStorageUploader.uploadAll()`. Outcome, first match wins: corrupt step → `KeptCorrupted`
   (fixed data is still uploaded); a session **from this sync** `Unsendable` / `SignedOut` / `Failed` →
   `UploadPending` (one stuck since an earlier sync is not in this storage, so it doesn't count); `clearStorage()` false → `NotCleared`; else `Cleared`. `NotOnServer` doesn't
   hold the clear back: its readings were already dropped, so keeping storage would only make
   every later sync download them again.
6. Always: release the wake lock, `link.disconnect()`, `host.stop()`. `Done.unplug` is true for
   AirBeam3 and Mini V1 (legacy's last step).

`AirBeamLink` gained `deviceState`, `downloadStorage()` and `clearStorage()`, delegating to the
connection only while the link is `Connected`, so the link still hands out no platform handles.
`KeepAwake` (`recording/KeepAwake.kt`): Android `WakeLockKeepAwake`, a partial wake lock with a
20 min safety timeout (manifest `WAKE_LOCK`); iOS `IdleTimerKeepAwake`, `idleTimerDisabled`.

*Status (2026-12-15):* P1–P6 implemented. Not yet checked on hardware: the iOS MTU, the 250 ms
marker lag, the 30 s idle timeout, and the wizard end to end. Still open: creating unknown mobile
sessions (decision 3), `sensor_type_id` for pre-v3 fixed sessions (§5.2), honouring
`Retry-After`, and retrying queued fixed uploads outside a sync.
