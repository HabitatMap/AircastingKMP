# Active Screen — Design Reference

> **Purpose.** Design context and decided rules for the **Active** tab (it replaced the
> Favorites tab — favourites live in My Data). Figma stays the source of truth for pixels.
>
> **File:** Figma "Air Casting app re-design" — fileKey `8AQfUtkIu9qgd4CAVNPbXB`
> **Captured:** 2026-11-08

## Figma URLs

| What | node-id | URL |
|------|---------|-----|
| Whole tab (all sections, all card states) | `461:2780` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=461-2780 |
| Card — "No data yet" | `1009:28154` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1009-28154 |
| Finish confirmation dialog | `1136:18936` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1136-18936 |
| Tab icon `sensors` | `1001:26037` | committed as `composeResources/drawable/ic_sensors.xml` |
| Fixed section (Live + Offline cards) | `1107:16828` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1107-16828 |
| Fixed session details (one dot on the map) | `1138:28153` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1138-28153 |
| Empty tab (all three sections empty) | `1137:27447` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1137-27447 |


## What the tab shows

Only the user's **own, running** sessions, in three collapsible sections with a count:
**Mobile sessions**, **Fixed sessions**, **Phone Microphone**. Not favourites, not dormant.

**All three sections are built** (Fixed added 2026-11-24). Fixed sessions are mirrored from the backend
into the DB (`FixedSessionsSync`) and the tab observes the DB, like mobile. The backend is their only
source of truth: the setup wizard writes nothing locally (`FixedSessionStarter`); the new session arrives
with the tab's next sync.

Phone Microphone — a MOBILE session with device_id = "Builtin" (legacy MicrophoneDeviceItem.DEFAULT_ID); ActiveViewModel splits these out of observeMobile(). Same card, tag PHONE MICROPHONE, one dB chip. Never DISCONNECTED. Empty card (Figma 1137:27447) opens the new-session flow.


## Card anatomy (all sections share it)

1. Header: type tag (`AIRBEAM MOBILE`), status badge (level of the selected stream — "Good"…;
   or "Connection lost"), overflow menu.
2. Name; meta row `AirBeam Mini • 1 min ago` (fixed adds `Indoor •`).
3. User tags.
4. Stream chips (`PM 1`, `PM 2.5`, `PM 10`, `Temp.`, `Hum.`); the selected one's value + unit
   with a level dot; chevron expands the chart.
5. Footer: **Finish recording** · **See details**.

## Card ⋯ menu (*added 2026-11-30*)

Figma draws the ⋯ on every Active card (`461:2780`) but no sheet behind it, so it opens an **Actions**
sheet styled like My Data's (`1014:31165`, shared `ActionGroup` / `ActionRow` in `ui/components/ActionList.kt`).
Rows, in this order (*decided 2026-11-30* with the developer):

| Row | Mobile · Phone mic | Fixed | Status |
|-----|--------------------|-------|--------|
| Add to favorites | ✓ | ✓ | stub |
| Set notification › | — | ✓ | built — threshold alerts screen (*2026-12-03*), fixed only like legacy `CreateThresholdAlertBottomSheet` |
| Add note | ✓ | — | built — the details screen's note sheet, over the tab |
| Share a session | — | ✓ | built — platform share sheet, as My Data's |
| Export to CSV › | ✓ | ✓ | built — My Data's CSV Export sheet |

Stubs are shown and inert.
**Set notification** (fixed, *added 2026-12-03*): closes the Actions sheet and opens the full-screen
"Set notification thresholds" route (`navigation/ThresholdAlertsRoute.kt` → `alerts/ThresholdAlertsScreen.kt`,
`ThresholdAlertsViewModel`), Figma 2218:2643 (frames 771:6877 all off, 795:6543 one on). Station card on top, then
one card per stream: switch, NOW badge (latest value, level colour), NOTIFY BELOW and NOTIFY ABOVE values in
the stream's unit (either may be blank), each with 24 h | 1 h chips, a one-line summary; Save in a fixed footer, closes the screen once the server took it. The
server does the checking and emails (see `API_V3.md` → threshold alerts). Hidden on mobile and phone mic, as in
legacy: the server can only alert on a stream it has, and a recording mobile session may not be uploaded yet.
Deviations from Figma, decided 2026-12-03:
- ~~NOTIFY BELOW left out~~ — built 2026-12-11 once the v3 alerts endpoints added `below`.
- The 24 h / 1 h chips are read as the **email frequency** (backend `frequency`, Daily / Hourly), not an averaging
  window — the server compares single measurements. The summary drops Figma's "average" wording to match.
- New rows default to 1 h (legacy default); Figma's sample shows 24 h selected. Open question for design.
**Export to CSV** (*added 2026-12-01*): closes the Actions sheet and opens the same CSV Export sheet as My Data
(`SessionExportViewModel`, see `MY_DATA_SCREEN.md` → Export). A recording mobile session exists on the server
once the upload loop has created it; before that the server answers 400 and the sheet says "upload pending". The split of Add notes / Share follows legacy:
`MobileActiveSessionActionsBottomSheet` offers Add note, `FixedSessionActionsBottomSheet` offers Share.
**Add note** (mobile, phone mic): closes the Actions sheet and opens the details screen's `NoteEditorSheet`
in its place (legacy opens `AddNoteBottomSheet` from the dashboard the same way). `ActiveViewModel.addingNote`
holds the uuid; `TabContent.AddNoteSheet` gets a `SessionNotesViewModel` keyed by it. A fixed uuid is ignored:
notes exist only on mobile sessions.
**Share** (fixed): `sessions.share_url` from the list sync (`ActiveFixedSession.shareUrl`) +
`?sensor_name=<selected chip>` — same link as My Data (`sessionShareLink`, see `MY_DATA_SCREEN.md` → Share).
No link from the server → the row is disabled with "Available once the session is uploaded".
State: `ActiveViewModel.actions` (uuid resolved to the card on each emission — a session that leaves the tab
closes its sheet).

## Mobile card states

| State | When | Body | Footer |
|-------|------|------|--------|
| **Live** | `RECORDING`, ≥1 stream has a reading | value + chips | Finish recording · See details |
| **No data yet** | `RECORDING`, no readings yet | spinner, "No data yet — We're gathering data from your AirBeam." | Finish recording · See details |
| **Connection lost** | `DISCONNECTED` | spinner, "Looking for your AirBeam…" | Finish & sync now · Finish and discard this data |

"Finish & sync now" (*wired 2026-12-21*) takes the session off the link and opens the storage sync
wizard, which finishes the session once its data is in — see `../airbeam/03-storage-sync.md`,
decision 3a.

**Finish recording confirms** (*decided 2026-11-08*, Figma `1136:18936`): "Finish recording
[session name]?" — "This will stop the session and move it to Past Sessions in My Data." —
**Keep recording** / **Finish session**.

## Rules (from legacy)

- **Active mobile session** = `type = MOBILE AND end_time IS NULL` (status `RECORDING` or
  `DISCONNECTED`).
- **Chip order** — Figma order: PM1, PM2.5, PM10, F (Temp.), RH (Hum.). Legacy
  `Session.streamsSortedByDetailedType()` sorts by `SensorName` ordinal (F, PM, PM1, PM2.5, PM10,
  RH), i.e. temperature first; the redesign moves it after the PMs.
- **Default selected stream** — legacy `SessionPresenter.selectStream`: the user's saved choice
  for this session → PM2.5 → the first stream in chip order.
- **Data source** — `LocalActiveSessionsRepository`: `selectActiveMobileLatestReadings` (joins
  sessions, streams, measurements) is the one change trigger; sessions and readings are then read
  in one transaction so a card never pairs a session with a stale reading list.
- **Level / colour** — the selected stream's latest value through `Thresholds.forSensor()`
  (aliases resolve `AirBeamMini-PM2.5` → `AirBeam-PM2.5`).

## Fixed sessions (*added 2026-11-24*)

- **Data source** (*persisted 2026-11-24*) — `LocalActiveFixedSessionsRepository` reads the DB
  (`selectActiveFixed` + `selectActiveFixedLatestReadings`, same shape as mobile), so the stored list shows
  at once, offline or after a restart. While the tab is subscribed it runs `FixedSessionsSync.syncList`:
  `GET /api/v3/fixed_sessions` (user token) at once, every 60 s (the AirBeam uploads about once a minute)
  and on `refresh()`. The sync writes the session row (`type = FIXED`, `last_reported_at` =
  `last_measurement_at`), its streams and each stream's newest reading. Signed out → no request. A failed
  sync is only logged; the stored rows stay. No migration for the new columns: testers reinstall.
- **One page of 500, 20 s timeout** (*changed 2026-11-26*, was newest 50): there is no active-only
  filter yet, so the sync asks for one page of the server's maximum (500, newest first) and stores them
  all; the ones with `finished_at` set go to Past. A full page took 11 s for an account with 212 fixed
  sessions, past OkHttp's default 10 s read timeout, so `FixedSessionsApi.listSessions` sets 20 s
  (request and socket) through Ktor's `HttpTimeout`. An active session older than the newest 500 is
  missed. The proposed `status=active` filter: [`SYNC.md` §5.2](../SYNC.md#52-changed-get-apiv3fixed_sessionsstatusactivefinished).
- **Finished only by the backend's `finished_at`** (*decided 2026-11-24*): a row's `end_time` (status
  `FINISHED`) is always a `finished_at` from the backend — from the answer to the user's own Finish
  (`POST .../finish`), or from a list / details sync that reports a stored session finished (e.g. on the
  web). Either way the DB flow drops its card from Active and it moves to My Data → Past Sessions. A
  session the list reports already finished is stored as finished (*changed 2026-11-25*, for Past
  Sessions; before, finished ones were never inserted). A `finished_at: null` never reopens a row (the sync doesn't touch
  status/`end_time` otherwise, so a list answered just before a finish can't undo it), and a row missing
  from the answer just stays.
- **Sign-out** (*decided 2026-11-24, widened 2026-12-11*): `AccountDataWiper` (started with Koin, runs for
  the process's life) deletes every session, fixed and mobile, cascading to streams and measurements,
  whenever no one is signed in — at launch too — so the next account never sees them. Like legacy
  `LogoutService`, which clears the whole DB.
- **Start time is never null** (*decided 2026-11-24*): the backend sets `start_time` when the session is
  created, before any measurement, so `sessions.start_time` stays NOT NULL. (The spec marks it nullable
  without saying when; a `/fixed_sessions` entry without one is skipped by `FixedSessionsSync`, logged.)
  A created session with no measurements yet — older AirBeams don't send one during setup — is stored and
  shows **No data yet**.
- **Active fixed session** = `finished_at == null` on the backend, the only source of truth. Sessions from
  the new app are finished manually by the user; it stays on Active, Offline or not, until then
  (*decided 2026-11-24*). Legacy has no "finish" for fixed, so every legacy-created session has
  `finished_at: null` — the backend is to finish those by its own criteria later; until then old ones among
  the newest 500 show as Offline.
- **Card states** (`activeFixedSessionCard`):

| State | When | Body | Footer |
|-------|------|------|--------|
| **Live** | last measurement within `FixedOfflineAfter` | value + chips | Finish recording · See details |
| **No data yet** | never reported (`last_measurement_at` and every reading null) — e.g. an older AirBeam's session, created on the backend, before its first upload | spinner, "No data yet" | Finish recording · See details |
| **Offline** | `now - last_measurement_at > FixedOfflineAfter` | spinner, "AirBeam lost WiFi connection" | Finish recording · See details |

- **Offline threshold** — `FixedOfflineAfter = 30 min` in `ActiveSessionCard.kt` (*decided 2026-11-24*, a
  TWEAK HERE constant): Offline once the fetched last measurement is more than 30 min old. Not from legacy (it has no such state). The backend's own `is_active`
  (Explore station details) means "reported in the last 24 h and not finished" — too slow for the
  "lost its Wi-Fi" card, and `/fixed_sessions` doesn't expose it anyway. Judged on `last_measurement_at`
  (when the AirBeam last reached the server), falling back to the newest reading's time.
- **No Reconnect button** (*removed 2026-12-02*): the phone can't reconnect a fixed AirBeam (Wi-Fi re-config
  over BLE isn't built), so the button only re-synced the list. Pull-to-refresh and the poll already do that.
- **Finish** (*added 2026-11-24*): same confirmation dialog, then `POST /api/v3/fixed_sessions/{uuid}/finish`
  (server stamps `finished_at`, drops later uploads). The answer's `finished_at` marks the row `FINISHED`,
  so the DB flow drops the card — no re-fetch. Nothing to stop locally. A failed call is only logged; the card stays and Finish can be tapped again. The
  finished row then shows in My Data → Past Sessions, as the dialog says.
- **Meta row** leads with the placement: `Indoor • AirBeam Mini • 1 min ago` (Outdoor likewise).
- **Time row** — start - newest reading, like mobile; omitted while `start_time` is null.

## Empty state

Each section keeps its header (count `0`, grey `surfaceContainerHigh` badge) and shows one card:
title, one line, outlined **Start … session** button. Every section's button opens the new-session flow
(`NewSessionRoute`) at the method step.

## Session details ("See details")

Figma `859:7216` — https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=859-7216

**Reuses the Explore station details screen** (`StationDetailsScreen` + `StationDetailsViewModel`)
rather than a copy (*decided 2026-11-14*):
- `StationDetails` carries `type: SessionType` (fixed/mobile) and `source: DataSource`
  (AirBeam / Government / PhoneMic) — the tag is their combination (`AIRBEAM MOBILE`,
  `PHONE MICROPHONE`, …), like legacy `Session.infoString`. Explore's own filter enum is
  `ExploreSource`.
- The ViewModel takes a `Flow<StationDetails?>`: Explore passes a one-shot network flow, our
  session `SessionDetailsRepository.observe(uuid)` — a live DB flow, so values update every reading
  while the chosen chip stays. `null` (session gone) → Error.
- The graph is a slot: Explore → `StationGraph` (24 h, network), session → `SessionGraph`
  (whole session, live DB). Both render through `GraphContent`.
- Koin: the session's ViewModel is the `SessionDetailsQualifier` definition.

Header shows user tags and Indoor/Outdoor; stats are **Now · Avg. · Min. · Max.** over the whole
session (rule in `DOMAIN_KNOWLEDGE.md` → *Own mobile session details*); Explore keeps
NOW · MIN. 24H · MAX. 24H, a finished session drops NOW — see `DetailsStats.kt`.

**Time line under the title** (*decided 2026-11-23, end rule changed 2026-11-24*), Figma
`1138:28732` — the "Location name" slot, bodyLarge / onSurface. Live and finished own sessions
both show **start - newest measurement** (max `measuredAt` over the streams), e.g.
`23/11/26, 13:34 - 23/11/26, 19:34` (UK shown; the date follows the user's Regional format); just
the start until the first measurement. This departs from legacy `DurationStringHelper` (start only
while live, finish tap as the end). The **Active tab card** shows the same line as its own row
under the name (bodySmall / onSurfaceVariant), ending at the card's `lastSeen`.
The meta row's "1 min ago" stays while live, is dropped once finished. Explore stations have no
such line (their location name needs reverse geocoding). Not built yet, like on the
station screen: Map tab, app-bar actions (favourite, alert), location name.

**Notes** (*added 2026-11-26*, Figma section `2174:10249`). Own **mobile** sessions only:
- App bar `add_notes` (live sessions only) opens "Bottom sheet - add notes" (`1138:28658`) → `AddNoteSheet`
  on `SettingsSheet` (Cancel / Notes / Done). Done and the outline Save both save. Rules in
  `DOMAIN_KNOWLEDGE.md` (Notes with photos).
- Segmented control becomes **Graph | Notes | Map** (`DetailsTab`; Notes only when the route passes the
  `notes` slot = mobile sessions, live or finished). Notes tab (`1245:15635`) = `SessionNotesList`: newest
  first; each `NoteCard` shows the date on the session's clock (regional format, not Figma's literal
  "Aug 26, 2026 · 2:15 PM") and the **selected chip's** reading at the note's time with its level dot
  (`NoteRepository.observeOnStream`). The threshold slider is hidden on this tab, as in Figma.
- Graph: each note is a "Timeline note indicator" (`1147:351`): a 24 dp disc with the 12 dp `ic_note`
  icon (Figma's `file-text`, `1145:29844`, tinted `onSurfaceVariant`), **on the line** at (note time on the session's wall clock, the selected stream's reading there):
  `noteMarkers` → `MeasurementChart(notes = …)` → `NoteMarkers` decoration, using Vico's own x/y mapping.
  A note with no reading on the selected stream gets no marker. Not tappable yet.
- Map (mobile track): the same disc at each note's own position (`TrackMap(notes = …)`, pinned with
  `centredOn`), above the track. Every note shows whatever the chip. Not tappable yet.
- Tapping a note card, live or finished session, opens "Edit notes" (`1140:29142`) — same
  `NoteEditorSheet`, text prefilled, red outlined Delete above Save (*decided 2026-11-27*, as legacy). Delete asks first
  (`ConfirmDialog`, "Delete this note?"), though neither Figma nor legacy does (*decided 2026-11-27*).
  The add-note app-bar action stays live-only.
- Photo: the add sheet's dashed "Add photo" (`1141:277`) opens `rememberPhotoCapture`; the taken photo
  replaces the slot with a camera button to retake (`1140:29086`). Figma's photo is a 380 dp square in a
  918 dp sheet, taller than a phone: the note sheet doesn't scroll, and the photo keeps the full width
  and takes the height left over, up to square, cropped to fill (*decided 2026-11-27*). Cards show it 140 dp tall on
  top; the edit sheet shows it read-only (the API could replace it via PATCH — not built).

**Track map** (`TrackMap` → `MapDotsOverlay`): while the session is live the newest dot — the
current measurement — gets a 2 dp white ring (*decided 2026-11-24*). The path is 4 dp wide at
50 % alpha `Primary Container` — half Figma's 8 dp opaque stroke (*decided 2026-11-24*).

### Fixed session details (*added 2026-11-24*, Figma `1138:28153`)

Same `StationDetailsScreen`, its own route `FixedSessionDetailsRoute` (one dot on a `StationMap` instead of
a track, and each subscription also syncs). Koin definitions under `FixedSessionDetailsQualifier`:
- Header (*from the DB since 2026-11-24*): `FixedSessionDetailsRepository` = the mobile
  `LocalSessionDetailsRepository` (rows map straight to `StationDetails`, so a fixed row without
  `start_time` works) + one `FixedSessionsSync.syncSession` → `GET /api/v3/fixed_sessions/{uuid}` per
  subscription. Stored values show at once; the synced ones arrive through the same DB flow. A failed sync
  is only logged. Streams in chip order, ids are the DB's.
- Graph (*from the DB since 2026-11-24*): `SessionGraph` with that qualifier — the stored readings, like
  mobile, plus one `FixedSessionsSync.syncMeasurements` per subscription: `GET /fixed_sessions/{uuid}/measurements`
  only after the stream's previous graph sync, at most the 24 h before its newest reading, then older
  readings are deleted (legacy rule, see `DOMAIN_KNOWLEDGE.md` → *Own fixed sessions' measurements*).
- Map: `StationMap`, one dot at the session's location. Indoor (placeholder `200, 200`) → no location
  → no Map tab.
- **Stats: NOW only** for now. Figma shows Now · Avg · Min · Max, but `/fixed_sessions` sends only the
  last reading and a fixed session can run for months, so whole-session avg/min/max need a server
  aggregate — open question for the backend. A **finished** fixed session drops NOW like a finished mobile
  one and shows **AVG. · MIN. · MAX. as `--`** until that aggregate exists (*decided 2026-11-25*); the
  level badge, which follows AVG., stays grey.

## Open (parked) questions

- Process death leaves a `RECORDING` row with nothing feeding it — check legacy handling.
