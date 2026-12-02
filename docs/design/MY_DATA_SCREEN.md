# My Data Screen — Design Reference

> **Purpose.** Design context and decided rules for the **My Data** tab and its **Past sessions**
> list. Figma stays the source of truth for pixels.
>
> **File:** Figma "Air Casting app re-design" — fileKey `8AQfUtkIu9qgd4CAVNPbXB`
> **Captured:** 2026-11-23

## Figma URLs

| What | node-id | URL |
|------|---------|-----|
| My Data, filled (Favorites + Past Sessions rows) | `925:18415` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=925-18415 |
| My Data, empty | `925:19406` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=925-19406 |
| Past sessions list, big cards ("View all") | `925:21111` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=925-21111 |
| Card ⋯ → Actions sheet | `1014:31165` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1014-31165 |
| Delete confirmation dialog | `958:14440` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=958-14440 |
| Rename sheet | `958:14626` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=958-14626 |
| Edit tags sheet (latest tags · matching tags) | `958:14911` · `958:14737` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=958-14911 |

## What the tab shows

Search bar, then two sections, each a title + count badge + "View all ›" and a horizontal row of
cards: **Favorites** (followed stations) and **Past Sessions** (the user's own finished sessions —
legacy's `MOBILE_DORMANT` tab).

**Built (2026-11-23):** Past Sessions only — section, empty card, "View all" list, See details.
**Parked:** Favorites, search, Filters, the list/card view toggle; in the card's ⋯ menu, Add to
favorites is a **stub row** (*added 2026-11-30*): drawn in Figma order, tap does nothing.
**Added (2026-12-01):** Export to CSV — see *Card ⋯ menu* → Export.
**Added (2026-11-25):** finished fixed sessions in Past Sessions — see *Fixed sessions* below.

## Decided rules

- **Which sessions:** finished rows (`end_time IS NOT NULL`) — mobile (AirBeam and phone mic) and
  fixed alike — newest start first. Phone mic = `device_id = "Builtin"`, tagged PHONE MICROPHONE.
- **Overview card** shows the selected stream's **session average**; the **list card** shows
  **Avg / Min / Max** over the whole session. Each value gets its own threshold colour; no
  thresholds / no value = grey dot and `--`.
- **Chips:** same order and default as Active (PM1, PM2.5, PM10, F, RH; saved → PM2.5 → first).
  Selection is in memory per screen.
- **Time range:** `<date>, <time> - <date>, <time>`, date and clock (US `1:34 PM`, others `13:34`) in the user's Regional format with a
  short year (UK `23/11/26`, US `11/23/26` — see *User-facing dates* in `KMP_ARCHITECTURE.md` §6),
  both dates always (*decided 2026-11-23*): a
  mobile session can cross midnight, and one format reads the same on every card.
  On the session's own time zone, like the details screen.
- **See details** opens the existing session details; the track map frames the whole track
  (`live = false`) instead of following the newest point. Its stats read **AVG. · MIN. · MAX.**
  (no NOW: nothing is current any more; legacy `*MobileDormantMvcImpl` hides stats altogether),
  the level badge follows AVG., and the meta row drops "x d ago" (*decided 2026-11-23*,
  `DetailsStats.kt`). The three cover the graph's visible window (*decided 2026-12-02*, see
  `DOMAIN_KNOWLEDGE.md` → Own session details). The time range has its own line — see `ACTIVE_SCREEN.md` → Session details.
- **Live-update cost:** the list re-queries only when the `sessions` table changes. The stats
  aggregate scans every past measurement, and an active recording writes each second — see
  `LocalPastSessionsRepository`. SD-card sync will need to re-trigger it.

## Card ⋯ menu (*added 2026-11-27*)

The ⋯ on every Past card (overview and list) opens the **Actions** sheet (Figma `1014:31165`): Edit ›,
Add to favorites, Share a session, Export to CSV ›, Delete. Favorites is an inert stub until that
feature exists (*decided 2026-11-30*, same as Active's "Finish & sync now"). Cancel
and Done both just close it: each row acts on its own. State lives in `PastSessionsViewModel` as
`menu` (uuid + step), resolved to the card on each emission, so a session that leaves the list closes it.

**Export to CSV ›** (*added 2026-12-01*) → the **CSV Export** sheet (Figma `717:4362`), which replaces the
Actions sheet: "Enter your email address below to receive a CSV file of your readings.", an email field and
**Send**. The **server** builds the CSV and emails it (`GET /api/sessions/export_by_uuid.json?uuid&email`,
public, not on v3 yet); the phone writes no file. Same sheet on Active's cards — `export/SessionExportViewModel`,
hosted by each route (`SessionExportHost`), opened by uuid.
- The field starts with the **account email** (legacy starts empty; Figma draws the label "Enter new email").
- Validation: legacy `isValidEmail` = Android `Patterns.EMAIL_ADDRESS`, ported as a common `Regex`; the
  address is trimmed. Invalid → field error, nothing sent.
- Done and Send both send. Answer **200** → the form gives way to legacy's toast text ("Exported sessions will
  be emailed within minutes…"); Done closes. **400** (spec: unknown uuid = a mobile session not created on
  the server yet) → "Session upload pending…" (legacy `SessionUploadPendingError`, which legacy shows for any
  refusal). Anything else / offline → "Couldn't send…". The form stays for a retry.
- **Why not a local file:** legacy builds a zipped CSV on the phone (`CSVHelper`) only for *locationless*
  sessions, which never reach the server. The rewrite has none, so every export goes through the server.

**Delete** → dialog "Are you sure you want to delete {name}?" — **Keep** / **Delete session**.
- **Offline-first tombstone** (*decided 2026-11-27*): Delete sets `sessions.deleted = 1`; the card leaves
  Past at once (`selectPast` filters it). The DELETE goes from the upload loop, not the screen:
  `SessionUpload` sees the tombstone, sends `DELETE /api/v3/{mobile,fixed}_sessions/{uuid}`, then purges
  the row (cascades to streams, measurements, notes, outbox rows). `204` and `404` (never created there,
  or deleted on the web) both count as done; anything else keeps the tombstone for the next pass.
  Deletes skip the loop's 60 s batching wait, like a finish.
- **Why not legacy's rule:** legacy `MobileDormantSessionActionsBottomSheet` refuses Delete offline (a
  toast), then `SessionManager.deleteSession` → `markForRemoval` + `sync_with_versioning`. The tombstone
  is the same idea without the network gate, the same pattern as the notes outbox.
- A tombstoned **mobile** session drops whatever it still had to upload: the loop's single pass at a time
  means its DELETE never races its own create.
- A tombstoned **fixed** session stays hidden through list syncs (`insertFixedIfAbsent` ignores it,
  `updateFixed` doesn't touch `deleted`). A list fetched before the DELETE landed and stored after the
  purge could bring it back until the next walk — accepted; the walk's deletion check (`SYNC.md` §3) ends that.

**Edit ›** → an **Edit** sheet with **Rename ›** and **Edit tags ›** (*decided 2026-11-27*: Figma draws
the Rename `958:14626` and Edit tags `958:14911` sheets but not how Edit reaches them — confirm with
design). Both sheets reuse the new-session wizard's `SessionField` / `TagsField` and its tag rules (a space
or comma ends a tag; the word still being typed is saved too). Done and Save both save. The latest /
matching tag suggestions are parked.
- **Online, like legacy** (*decided 2026-11-27*): `RemoteSessionEdits` sends `PATCH
  /api/v3/{mobile,fixed}_sessions/{uuid}` with `title` + `tag_list`, and only then writes the row. A failure
  keeps the sheet open with "Couldn't save…". Legacy `MobileDormantSessionActionsBottomSheet` refuses Edit
  offline and `SessionManager.updateSession` writes the row on success. No outbox: a fixed list sync would
  overwrite an edit the server never got.
- **Blank name** is refused (legacy `EditSessionBottomSheet` does the same).
- **`404`** still saves locally: a mobile session not created on the server yet (its create sends the new
  name), or one deleted there. Edge: a rename landing while that session's create is in flight keeps the
  old name on the server.

**Share a session** → the platform share sheet (`rememberShareText`, expect/actual: Android
`ACTION_SEND` chooser, iOS `UIActivityViewController`) with "View my AirCasting session:\n<link>".
- **Link** = `sessions.share_url` + `?sensor_name=<selected chip>` (URL-encoded) — `PastSessionCard.shareLink`.
  The server's link opens only with a stream (`API_V3.md`); legacy `ShareHelper` appends it the same way,
  from a stream radio list. The rewrite uses the chip selected on the card instead of a second picker.
- **Where `share_url` comes from:** mobile — the create answer (or `GET` on a `409` read-back) in
  `MobileSessionUpload`; fixed — every list/details sync (`updateFixed`).
- **Not on the server yet** (recorded offline, no `share_url`): the row is disabled with "Available once the
  session is uploaded". Legacy let the tap through and then showed "Session upload pending".

## Fixed sessions (*added 2026-11-25*)

- **Only when the backend says finished:** a fixed row has an `end_time` only from the backend's
  `finished_at` (see `ACTIVE_SCREEN.md` → *Fixed sessions*), so Past Sessions lists exactly those. Legacy
  fixed sessions all have `finished_at: null`: none show here until the backend finishes them.
- **Every session, via the list walk** (*decided 2026-11-30*, reverses 2026-11-26): `SessionsWalk` walks
  both lists to the last page on app start, sign-in, this screen coming on screen (throttled to 10 min)
  and pull-to-refresh — see [`SYNC.md` §3](../SYNC.md). Mobile sessions recorded elsewhere (another phone,
  the legacy app, the web) show too; their card shows the server's average until their details open.
- **Pull-to-refresh** on My Data and the full Past list (and on Active) forces a walk, whatever the
  throttle.
- **Card values: `--`** (*decided 2026-11-25*): whole-session Avg / Min / Max need a server aggregate
  (`/fixed_sessions` sends only the last reading; locally we keep at most 24 h), so a fixed card's
  aggregates are null — grey dot, `--`. The stats query doesn't join fixed streams' readings at all.
- **Tag** AIRBEAM FIXED; **See details** opens the fixed session details (`FixedSessionDetailsRoute`),
  whose stats are AVG. · MIN. · MAX. of the graph's visible window (*decided 2026-12-02*).
