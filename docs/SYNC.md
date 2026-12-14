# AirCasting — Session sync & fetch policy (server → phone)

How the phone keeps its copy of the user's **sessions** (metadata) and **measurements** up to date
with the backend: what legacy did, what the rewrite does today, and the target design that waits on
backend work. Upload (phone → server) is a separate mechanism — the outbox, see
[`API_V3.md` → When the uploader runs](./API_V3.md#when-the-uploader-runs--decided-2026-10-19).

Related: [`DOMAIN_KNOWLEDGE.md` §4](./DOMAIN_KNOWLEDGE.md#4-sync-mechanisms) (all sync flows, incl. device
sync), [`design/ACTIVE_SCREEN.md`](./design/ACTIVE_SCREEN.md), [`design/MY_DATA_SCREEN.md`](./design/MY_DATA_SCREEN.md).

---

## 1. Measurements — fetched lazily (*decided 2026-11-25*)

**Legacy fetched eagerly.** `PeriodicallyDownloadFixedSessionMeasurementsService` sends one request per
fixed session in the local DB every 60 s while the app is in the foreground (it is paused in the
background). That covers `SessionDao.byType(FIXED)`: every own session the backend sync stored (active
**and finished**, opened or not) plus every followed one. `DownloadFollowedSessionMeasurementsService`
downloads the followed ones once more on each return to the foreground (`SessionManager.onAppToForeground`).
`SessionsController.onExpandSessionCard` downloads the one card the user expands. Each request is capped by
`LastMeasurementSyncCalculator`: the last 24 h on first fetch, then incremental, so a finished session
costs one empty request a minute indefinitely, and a fresh login pulls 24 h × every stream × every fixed
session the user ever owned. The legacy commits (`238e785eb`, 2020-09; `fec30f586`, 2021-03) give no
reason. The likely one: the pre-v3 session list carried no latest value, so the card's NOW value and
colour could only come from local measurements. Threshold alerts were never a reason; they are
server-side (now `/api/v3/fixed_sessions/{uuid}/threshold_alerts`).

The rewrite doesn't need that, because the list payload carries each stream's newest reading. So:
- **Own active, card:** the list sync (`FixedSessionsSync.syncList`) re-runs every 60 s while the Active
  tab is subscribed (`LocalActiveFixedSessionsRepository`). One request for all sessions, not one per
  session.
- **Own active, just started:** the wizard's success pulls the new session at once
  (`FixedSessionStarter.refresh` → `FixedSessionsSync.syncSession`, *decided 2026-12-14*), so its card
  is on Active when the wizard closes instead of after the next 60 s `syncList`. A failed GET is only
  logged; the next list sync catches up.
- **Own session, graph:** fetched only when its details open (`FixedSessionsSync.syncMeasurements`; the
  24 h cursor rules are in [`DOMAIN_KNOWLEDGE.md` §4 item 5](./DOMAIN_KNOWLEDGE.md#4-sync-mechanisms)).
  While the graph of an **active** session stays open, it re-syncs every 60 s (*decided 2026-12-01*,
  `FixedSessionDetailsRepository`): `syncSession` first (moves the newest reading the cursor fetches up
  to, and learns a server-side finish, which ends the loop), then `syncMeasurements`. Two small requests
  a minute per open graph; finished sessions never poll. "Open" = on screen: `SessionGraphViewModel`
  reads the repository through `stateIn(WhileSubscribed(5 s))`, so a graph under another screen or in a
  backgrounded app stops 5 s later and catches up (one sync) when visible again.
- **Explore station, graph** (someone else's AirBeam, government station; never stored): the 24 h before
  the stream's newest reading on open, then every 60 s while the graph is on screen (`stateIn(WhileSubscribed(5 s))`;
  back on screen it polls at once if the last fetch is a minute old), one request for
  what came after the previous fetch up to *now* (`StationGraphViewModel.poll`,
  `StationMeasurementsRepository.since`, *decided 2026-12-01*). Capped at the endpoint's 12 h; a failed
  round retries its range next minute. The header (NOW value) re-fetches the station every 60 s while
  on screen (`StationDetailsRepository.refreshing`; `StationDetailsViewModel` collects it only while its
  state is collected, `WhileSubscribed(5 s)`); a failed refresh keeps the shown values.
- **Own finished:** fully lazy; the cursor means a revisit fetches nothing new. A finished **mobile**
  session downloaded by the walk fetches its whole history once, on details open (§3).
- **Favourites (not built):** eager for the **latest value only**, refreshed while the Favourites screen
  is visible, routed by what the favourite is. *Own active:* the same `syncList` as Active, one request
  for all of them. *Own finished:* nothing, because the value never changes. *Someone else's AirBeam or a
  government station:* the Explore station detail's `streams[].last_measurement`, one request per
  station. Never the measurements endpoints: they take one stream per request and return readings, not a
  latest value. They serve only the graph, lazily, when a favourite's details open. A favourited own
  session is a flag on its existing row, not a copy (legacy `SessionFollower` copied readings into
  `active_session_measurements`). The list stays local (no backend endpoint).
- **Background:** nothing, as in legacy.
- **Never full history.** At ~5 streams × 1 reading/min, one AirBeam is ~7,200 rows/day (~2.6 M/year),
  and the v3 endpoint's 12 h window cap means ~730 requests per stream per year. No screen shows more
  than 24 h. A long-range chart, if wanted, needs a server-side aggregated endpoint (hourly/daily
  averages), not raw readings synced to the phone. Mobile sessions are the exception: they are recorded
  on the phone, so they are local in full anyway.

---

## 2. Session metadata — legacy: `sync_with_versioning`

`SessionsSyncService.sync()` POSTs a **manifest** of every local session except the recording one —
`[{ uuid, deleted, version }]` (`SyncSessionParams`) — to `/api/user/sessions/sync_with_versioning.json`.
The server diffs it against its own copy and answers three lists:
- `deleted` — delete locally. Also how the phone's own deletes went out: `SessionManager.deleteSession` →
  `markForRemoval` (soft delete) → `sync()`. The rewrite keeps the soft delete (`sessions.deleted`) and
  sends a plain v3 `DELETE` from the upload loop instead — see `design/MY_DATA_SCREEN.md` → *Card ⋯ menu*.
- `upload` — the server lacks these; the phone sends the whole session.
- `download` — the server's `version` is newer; the phone fetches the session (`SessionDownloadService`:
  session + streams, no measurements — those come from §1's poller).

Edits never went through it: `update_session.json` was called directly. Triggers: see
`DOMAIN_KNOWLEDGE.md` §4 item 5.

**Not copied** (*decided 2026-11-25*):
- It bundles three jobs. Upload already left it (the outbox, *decided 2026-10-19*). Outgoing edit/delete
  are plain REST on v3 (`PATCH` / `DELETE /…/{uuid}`).
- It compares **state**: every sync sends the whole manifest, so its cost grows with the user's total
  session count. Real accounts have **1000+ sessions**. A client-side diff of an ids-only list has the
  same problem (and the v3 lists are paginated anyway).
- v3 has no equivalent endpoint.

Only the incoming direction (changes made elsewhere: web, another phone, backend jobs) needs a
mechanism. That's §4.

---

## 3. Today — the authoritative list walk (*decided 2026-11-30*)

Every session the user owns is in the DB once the phone has been online: Past must not depend on how far
someone scrolled. So the phone walks both lists to the last page, metadata only; measurements stay lazy
(§1). This reverses the 2026-11-26 "Past has no sync of its own" call, and replaces the change feed as the
plan (§4 is shelved, not dropped).

**Why the walk, not the feed.** The spec now makes the list the sync mechanism. `GET /api/v3/mobile_sessions`:
*"The list is authoritative: walk it to the last page, and a session the client holds locally but never
saw has been deleted server-side."* The deprecated `sync_with_versioning` points to it as its replacement.
`/sessions/changes` is not in the spec. The walk exists today, and its cost is acceptable: ~1–2 KB of JSON
per session, a few hundred KB gzipped for 1000 sessions, 2–3 requests per type at `per_page=500`.

### `SessionsWalk` — when it runs
- **Triggers:** app start, sign-in, My Data or the full Past list coming on screen (`ON_RESUME`, so also
  the return to the foreground there), and pull-to-refresh on Active, My Data and the full Past list.
- **Throttle:** an automatic trigger within 10 min of the last *successful* walk does nothing.
  Pull-to-refresh always walks.
- **One at a time:** a trigger while a walk runs waits for it rather than starting another. The finished
  walk counts as this trigger's walk only if it ran for the same account. A sign-in that waited on the
  previous account's walk (say, its pull-to-refresh) still walks for the new account (*2026-12-14*).
- **Fixed and mobile walk in parallel**, each its own failure: one failing doesn't stop the other.
- **Active keeps its own 60 s `syncList`** (one page, for each stream's latest value). Pull-to-refresh
  on Active runs both.

### Walk rules (`FixedSessionsSync.syncAll`, `MobileSessionsSync.syncAll`)
- **Pages `1..total_pages`**, each stored as it arrives (the UI fills from the DB as pages land). The
  list is ordered by upload time, newest first; screens sort by `start_time`.
- **Upsert by uuid, server-owned columns only.** Never `INSERT OR REPLACE` (it cascades the streams and
  measurements away). Rows deleted on the phone stay deleted (`deleted = 1` is never touched).
- **Fixed:** as `syncList` (§1), on every page. A `finished_at` finishes the row; a null one never
  reopens it.
- **Mobile — only finished ones:** `finished_at == null` means it's still recording or uploading
  somewhere; the server copy is behind that phone's. Skipped until a later walk sees it finished.
- **Mobile — only ones the server owns:** a row this phone recorded is left alone until its upload
  finished (`is_finished_on_server = 1`). A downloaded row is stored with `is_finished_on_server = 1`, so
  the upload loop never touches it.
- **Mobile — card values:** the list's streams carry `average_value` only (no min/max), stored as
  `measurement_streams.server_average`. Past shows it until the session's measurements are downloaded;
  then avg/min/max come from them.
- **Deleted elsewhere:** after a **complete** walk (every page answered, and the unique uuids seen ≥
  `meta.total` from page 1), each stored session the server owns but the walk never saw is a candidate.
  Offset paging can skip one when a session is deleted mid-walk (the rest shift up by one), so each
  candidate is confirmed with `GET /{type}_sessions/{uuid}`: deleted locally only on `404`. Deletions
  are rare, so that's a few extra calls.
- **Signed out → no request; signing out deletes everything** (*decided 2026-12-11*): `AccountDataWiper`
  deletes every session, fixed and mobile, uploaded or not, plus the user's threshold overrides, whenever
  no one is signed in (at launch too). Like legacy `LogoutService.clearDatabase` (`clearAllTables`), so
  the next account never sees the previous one's sessions. The server's threshold defaults stay.
  **Before that, Sign out uploads** (`UploadingSignOut`, legacy `LogoutService.logout` → `sync()`): it is
  refused while a mobile session is RECORDING/DISCONNECTED (stop it first), then drains the upload loop
  (`MobileUploadLoop.drainOnce`) while the token is still set (the uploaders skip without one), then
  ends the session. If the drain fails, the user is asked before anything is discarded; Cancel keeps them
  signed in and the loop retries. Legacy instead skips a recording session and wipes even after a failed
  sync, losing data. Account deletion and a 401 end the session directly, without the upload.
  **A sync answer that arrives after the account changed is dropped** (*2026-12-14*): the wipe runs once,
  on sign out, but a request already in flight (the Active tab's 60 s poll, a details poll, a walk page)
  used to store its answer afterwards, so the old account's sessions showed up under the next one. Every
  sync gets its token from `AuthSession.attempt`, which hands out a `SignedIn`; its `write` is the only
  way to store an answer and checks, inside the transaction, that the token is still the signed-in one.
  Legacy narrows the same race with a `delay(1000)` before `clearAllTables` and a disabled login button
  while logout runs; a slower request still lands, so we don't copy it.

### Mobile measurements — on details open
A downloaded mobile session has no readings. When its details open, each stream with none stored and no
`synced_until` fetches `[start_time, end_time]` in 12 h windows (the endpoint's max, both bounds
inclusive, de-duplicated by the `(stream_id, time)` key), with their locations, then sets `synced_until`.
Once only: a finished session never changes. A session recorded on this phone already has its readings
and fetches nothing.

### Mobile notes — on every details open (*added 2026-11-30*)
Notes can still change on the web after a session finishes, so every details open of a session the
server owns (`is_finished_on_server = 1`, including one recorded here) runs
`GET /mobile_sessions/{uuid}/notes` (`MobileSessionsSync.syncNotes`). Matched by `notes.remote_id`:
- **New there** → stored with its `remote_id` (so it isn't sent back) and its photo, downloaded from
  `photo_location` (a full URL, no auth). A failed photo download stores nothing, and the next open retries.
- **Edited there** → text, time and location updated, unless the note has an unsent edit or delete
  here: the phone's version wins and the outbox sends it.
- **Gone from the list** → removed, but only notes whose `remote_id` was already known before the list
  was fetched. A note uploaded while the list loads isn't in it yet.
- **A note being created right now** (`remote_id IS NULL`) → nothing is written for that session. The
  list may already hold its server copy, which would otherwise land here as a duplicate. The next open
  syncs.
- `date` is the recording phone's wall clock in the session's zone (as sent, §API_V3 "Add-note body");
  only its first 19 characters are read, so a `.000Z` suffix doesn't shift it.

### Asks for the backend (instead of the feed)
1. **List latency.** 212 fixed sessions took 11 s (hence the 20 s list timeout). Likely an N+1 on the
   stream aggregates; fixing it helps the web too.
2. **Stable order.** Confirm "upload time" never changes once set, or sort by `(created_at, id)`.
3. **`status=active` on `/fixed_sessions`** (§5.2): still wanted for Active, independent of the walk.
4. **Fixed `start_time` is off by the zone's UTC offset** (*found 2026-12-02*). `FixedSessions::Creator`
   stores `start_time_local: Time.current`, a true-UTC instant, in a column that holds local-as-UTC.
   `FixedSessions::SessionSerializer` then converts it back through the session's zone
   (`Utils.from_local_as_utc`). East of UTC, `start_time` comes out that many hours **early**
   (Europe/Sofia: 2 h before the first reading, seen on two sessions). The ingester's
   `update_start_time_local_if_earlier!` never corrects it, because the bad value is already earlier.
   West of UTC it comes out late, and the first upload replaces it, so US sessions look fine. Fix:
   `Utils.to_local_as_utc(now, time_zone)` for `start_time_local`/`end_time_local` in `create_session`.
   The phone stores `start_time` as sent, so existing sessions need a backend data fix too. Not
   worked around here, because the backend is the source of truth for fixed sessions.

### When to reopen the feed
Measure a walk on a real 1000+ session account (time, bytes). Ask for `/sessions/changes` if a walk takes
over ~1–2 min, or if changes made elsewhere must show faster than "on the next walk".

### Still true
- Legacy fixed sessions all have `finished_at: null` until the backend finishes them itself.
---

## 4. Shelved — a change feed of the user's sessions (*proposed 2026-11-25, shelved 2026-11-30*)

> **Shelved for the list walk (§3).** The backend made the list authoritative and never specced the
> feed. Kept as the design to ask for if the walk's measured cost gets too high (§3 → *When to reopen
> the feed*).

Read **changes since a cursor**, not the whole state: the cost grows with what changed (usually 0–2
sessions per visit), not with the account's size.

### Who stores what
**Server, per session row** (its own bookkeeping; nothing per phone):
- `updated_at` — set to *now* by the server on every **metadata** change, whoever made it: create, edit
  (title, tags, notes), finish (incl. auto-finish), delete. **Not** on new measurements — otherwise every
  active fixed session changes every minute.
- `deleted_at` — set instead of removing the row (soft delete). Normal endpoints hide such rows; the
  feed returns them as **tombstones** `{ uuid, deleted: true }`.

**Phone:** one `cursor` value in the DB = "I've seen every change up to here". The server never learns
it; the phone sends it as a query parameter. Written only after the page it came with is stored, **in
the same transaction**, so a crash mid-walk resumes where it stopped.

### Rules
- **Mobile sessions appear only once finished.** Until then the recording phone is the only owner; the
  echo of a still-uploading session would carry a server copy behind the phone's (e.g. no `end_time`).
  Filtering them out doesn't lose them: `/finish` bumps `updated_at` past any cursor, so the session
  shows up then. Fixed sessions appear in any status.
- **Tombstones for every deletion**, finished or not — a session deleted on the web while still
  uploading must still reach the phone.
- **Cursor = `(updated_at, id)`, opaque to the client.** A bulk job (e.g. auto-finishing ~160 legacy
  sessions) stamps many rows with the same `updated_at`; a time-only cursor either skips the rest of the
  group at a page boundary (`>`) or loops on it (`>=`).
- **Every apply is idempotent:** upsert by uuid, delete-if-present. Our own changes come back through the
  feed (we `PATCH`, the server bumps `updated_at`); applying them again changes nothing. Duplicates are
  harmless; only a missed change would hurt.
- **Upserts write only server-owned columns.** Local-only ones (`is_finished_on_server`, outbox state,
  local file paths) are never touched.
- **Expired cursor → full resync.** If tombstones are hard-delete log entries that get pruned, a cursor
  older than the log gets `410 cursor_expired`: clear the cursor, walk the full feed, delete stored rows
  that didn't appear. With soft deletes this never happens.
- **Uploader meets a deleted session:** `404 session_not_found` on an upload → the session is gone; drop
  its outbox rows instead of retrying forever.
- **Active keeps the list endpoint.** The active set is small and Active needs each stream's latest value
  every 60 s, which the feed deliberately doesn't carry: `GET /fixed_sessions?status=active`.

### Flows
Sessions A, B finished; C fixed, active.

**10:00 — Past opened, first time.** The screen shows the DB at once (empty on a fresh install); the
sync runs alongside and the DB flow updates the list.
`GET /sessions/changes` (no cursor) → `A (09:00)`, `B (09:30)`, `next_cursor = B@09:30`, `has_more: false`.
Store A, B + cursor in one transaction. With 1000+ sessions this walks many pages — **once per install**.

**Elsewhere:** 11:00 A renamed on the web (`A.updated_at = 11:00`) · 12:00 B deleted on the web
(`B.deleted_at = B.updated_at = 12:00`, row kept) · 12:30 C finished (`C.updated_at = 12:30`).

**13:00 — Past opened again.** `GET /sessions/changes?cursor=B@09:30` →
`A (11:00)` → update the title · `{ B, deleted }` → delete B · `C (12:30)` → store C, now finished, so it
joins Past · `next_cursor = C@12:30`. One request, three entries, whatever the account's size.

**13:05 — again.** `cursor = C@12:30` → empty. One tiny request.

**14:00 — C renamed in the app.** `PATCH /fixed_sessions/C`; the server bumps `C.updated_at = 14:00` as
for any edit; the phone updates C from the response. **14:10** the feed returns `C (14:00)` — our own
change echoed; the upsert changes nothing; cursor → `C@14:00`. A `DELETE` works the same: row removed
locally at once, the later tombstone is a no-op.

**Another phone** keeps its own cursor and gets the same changes on its next visit.

---

## 5. The backend ask (*drafted 2026-11-25; 5.1 shelved 2026-11-30*)

What we ask for now is in §3 → *Asks for the backend*; 5.2 stays wanted.

### 5.1 New: `GET /api/v3/sessions/changes` — bearer, own sessions

| Query | |
|---|---|
| `cursor` (opt) | opaque, from the previous answer's `next_cursor`. Absent → from the beginning |
| `per_page` (opt) | default 100, max 500 |

```json
{
  "changes": [
    {
      "uuid": "6f1c…",
      "type": "FixedSession",
      "updated_at": 1793282400000,
      "deleted": false,
      "session": {
        "uuid": "6f1c…",
        "title": "Backyard",
        "tag_list": "home",
        "is_indoor": false,
        "time_zone": "Europe/Warsaw",
        "start_time": 1790000000000,
        "finished_at": 1793280000000,
        "latitude": 50.06,
        "longitude": 19.94,
        "device": { "model": "AirBeamMini" },
        "streams": {
          "AirBeamMini-PM2.5": {
            "sensor_name": "AirBeamMini-PM2.5",
            "unit_symbol": "µg/m³",
            "stats": { "avg": 8.4, "min": 0.0, "max": 61.0 }
          }
        }
      }
    },
    {
      "uuid": "a90e…",
      "type": "MobileSession",
      "updated_at": 1793286000000,
      "deleted": true
    }
  ],
  "next_cursor": "eyJ1IjoxNzkzMjg2MDAwMDAwLCJpZCI6NDcxMn0",
  "has_more": false
}
```

- **Order** `(updated_at, id)` ascending. `next_cursor` is always present (also on the last page — the
  phone saves it for next time); `has_more: true` → request again with it.
- **`session`** = the same shape as `GET /{fixed|mobile}_sessions/{uuid}`, **without** measurements and
  without fixed streams' `last_measurement` (that changes without bumping `updated_at`, so it would be
  stale; Active gets it from 5.2). Absent on tombstones.
- **Includes:** fixed sessions in any status; mobile sessions only once finished; a tombstone for every
  deleted session.
- **`stats`** (whole-session `avg`/`min`/`max` per stream, computed once at finish) only on finished
  sessions. Not needed for the details screen: its stats cover the graph's visible window, which the
  phone computes from the readings it already has (*decided 2026-12-02*). Only the cards' whole-session
  values would use it.
- **`410`** `{ "error_code": "cursor_expired", "message": "…" }` if the cursor predates the retained
  deletions — only needed if deletes are hard deletes.

### 5.2 Changed: `GET /api/v3/fixed_sessions?status=active|finished`
A list filter (`finished_at` null / set), still paginated as today. Active calls `status=active` every 60 s
instead of one 500-entry page of every session, so its 20 s timeout can go back to the default. Answer unchanged
(`{ sessions, meta }`, streams with `last_measurement`).

### 5.3 Data rules
- `updated_at` bumped on create, edit, notes changes, finish (incl. auto-finish), delete — not on
  measurements.
- `start_time` non-null in the spec (the backend sets it at creation; today the client skips entries
  without one).
- Legacy fixed sessions auto-finished by the backend's own criteria — otherwise `status=active` returns
  all of them.

### Open questions for the backend
1. Are sessions soft-deleted (`deleted_at`)? If not, how long can deletions be kept?
2. Can the cursor be opaque (encoding `(updated_at, id)`)?
3. Does any existing write path change session metadata without touching `updated_at`?

### Open on our side
- ~~Should mobile sessions recorded on another phone (or in the legacy app) show in Past?~~ **Yes**
  (*decided 2026-11-30*, product): the walk (§3) stores them; their measurements download when their
  details open.
- ~~Polling the details graph while an active session's details stay open (§1).~~ **Yes**, every 60 s
  (*decided 2026-12-01*).
