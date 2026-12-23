# AirCasting — `/api/v3` (current API surface)

> **Source of truth:** <https://experimental.aircasting.org/api-docs/index.html> — the OpenAPI spec
> ("AirCasting Mobile & Web API"), **ahead of prod** <https://aircasting.org/api-docs/index.html>.
> The Swagger UI is JS-rendered, so fetch the raw spec instead:
> `curl -sL https://experimental.aircasting.org/api-docs/swagger.yaml`
> (rswag; source in GitHub `HabitatMap/AirCasting` at `swagger/swagger.yaml`).
>
> **Captured:** 2026-10-15 from the experimental spec. When this doc and the spec disagree, the spec wins.
>
> **Companion:** [`BACKEND_ENDPOINTS.md`](./BACKEND_ENDPOINTS.md) — legacy endpoints mined from the old
> Android app; most of it is now the **deprecated** pre-v3 surface.

---

## Read this first

The spec says it outright:

> Tags marked **[DEPRECATED]** are served only for already-released mobile builds — **build new
> clients against the `/api/v3` endpoints.**

So: **this app targets `/api/v3`.** The pre-v3 `/api/...` paths in `BACKEND_ENDPOINTS.md`
(`/api/realtime/*`, `/api/sessions`, `/api/user/sessions/*`, `/api/fixed/sessions/*`) exist only to keep
shipped builds alive.

Endpoints are tagged **by client** — `Mobile app:` (iOS/Android) vs `Web app:` (web frontend).
**No endpoint is used by both.** We build against the `Mobile app:` tags; the `Web app:` v3 reads are
listed below only so we recognise them when scanning the spec.

### Auth

| Scheme | Header | Used by |
|---|---|---|
| `bearer_auth` | `Authorization: Bearer <user_token>` | **all `/api/v3`** — use this |
| `basic_auth` | `Authorization: Basic base64("<user_token>:X")` | legacy pre-v3 `/api` — this app no longer uses it (threshold alerts moved to v3 bearer, 2026-12-11) |

The pre-v3 account endpoints this app still calls (`/api/user*`) were migrated by the backend to
accept **bearer** too, so the app sends `Bearer <user_token>` there (`aircastingBearerAuth`).
One exception: sign-in itself, `GET /api/user.json` with HTTP Basic `login:password` — that is how
the token is obtained in the first place. (The legacy `/api/fixed/threshold_alerts` reads only
`Basic <user_token>:X`; the app left it for the v3 alerts endpoints on 2026-12-11.)

`<user_token>` comes from sign-in (`GET /api/user.json`). Note the **session token** returned by session
creation is a *different* token, handed to the AirBeam over BLE for its own uploads.

### ⚠️ ALPHA

Everything below marked **[A]** is flagged `[ALPHA]` in the spec — the shape can still move.
Re-read the spec before building against one.

---

## Mobile sessions — tag `Mobile app: Mobile sessions`

AirBeam mobile (moving) sessions.

> Server → phone changes (web edits/deletes): the phone walks the list to its last page, as the spec
> says (*"the list is authoritative"*) — see [`SYNC.md` §3](./SYNC.md).

| Method | Path | Query / body | |
|---|---|---|---|
| GET | `/api/v3/mobile_sessions` | `page`, `per_page` | list own sessions **[A]** |
| POST | `/api/v3/mobile_sessions` | JSON body (below) | create |
| GET | `/api/v3/mobile_sessions/{uuid}` | — | show **[A]** |
| PATCH | `/api/v3/mobile_sessions/{uuid}` | partial JSON; empty `tag_list` clears tags | update **[A]** |
| DELETE | `/api/v3/mobile_sessions/{uuid}` | — | delete **[A]** |
| POST | `/api/v3/mobile_sessions/{uuid}/finish` | JSON `{ finished_at }` | sets `finished_at` to the client's stop time **[A]** |
| GET | `/api/v3/mobile_sessions/{uuid}/measurements` | `sensor_name` (req), `start_time`, `end_time` | read **[A]** |
| POST | `/api/v3/mobile_sessions/{uuid}/measurements` | **binary** (below) | upload **[A]** |
| GET · POST | `/api/v3/mobile_sessions/{uuid}/notes` | — · JSON | list · add **[A]** |
| PATCH · DELETE | `/api/v3/mobile_sessions/{uuid}/notes/{id}` | JSON · — | edit · delete **[A]** |

**Create body** — required: `uuid` (canonical UUID), `title`, `time_zone` (IANA), `contribute` (no server
default, send it), `device { mac_address, model, name? }`, `streams[]` (min 1).
Optional: `tag_list`, `latitude`, `longitude`.

**Add-note body** — plain JSON (not multipart): required `text`, `date` (ISO 8601 wall clock the phone
saw, no zone, e.g. `2026-08-14T10:00:00`), `latitude`, `longitude`; optional `photo` = base64 image, max
5 MB decoded (`413` when the body is too big). `201` returns the note with its server `id` (address it by
that) and `number` (ordering key only, server-allocated). **No idempotency key, no server dedup:** a POST
whose response is lost and is retried creates a second note. Accepted as rare (*decided 2026-11-26*);
if it shows up, before retrying a timed-out create, list the notes and adopt the one with the same
`date` + `text`.

A stream is `{ sensor_name, unit_symbol }` for **known sensors** (AirBeam PM1/PM2.5/PM10/RH/F and
`Phone Microphone`). A **custom sensor** must also send `measurement_type`, `measurement_short_type`,
`unit_name` and `thresholds { very_low, low, medium, high, very_high }` (ascending); its fields cap at 64
chars and it may not reuse a built-in `sensor_name`.

Each sensor **type** may appear once per session — `AirBeamMini-PM2.5` and `AirBeam2-PM2.5` are the same
type (`AirBeam-PM2.5`). Built-in `sensor_type_id`s are **1–99**, globally stable; custom sensors get
**100–255**, unique within the session.

Call create once at the start of a recording, then stream measurements to `.../measurements`.

**All streams go in the create call** — *decided 2026-10-16.* v3 has no endpoint to add a stream to an
existing session, and a frame needs the `sensor_type_id` that only the create response hands out. So
the recording flow must know every stream before create (the AirBeam reports its sensors on connect)
and never create one lazily on a sensor's first measurement. A local stream without `sensor_type_id`
can never be uploaded: the uploader skips its rows (they stay in the outbox) and logs an error.

**Create body is flat** — the fields above sit at the top level, not under a `session` key.
**`201` response:** `{ share_url, streams[] { sensor_name, sensor_type_id } }` — write each
`sensor_type_id` back onto the local stream. A `409 session_uuid_taken` on a retry usually means an
earlier create landed and its response was lost: read the ids back from `GET .../{uuid}`, whose
`streams` is an object keyed by `sensor_name`, each with a nullable `sensor_type_id`.

**`/finish` takes the client's stop time** — *agreed with BE 2026-10-16, in the spec since
2026-10-19.* Body `{ "finished_at": <epoch ms, UTC> }`; omit it or send `null` and the server stamps
its own clock. A `finished_at` **in the future** (by the server's clock) is `400 validation_error` —
so a phone clock running ahead can get a `/finish` sent right after stopping rejected. That heals
itself: the uploader backs off and retries, and by then the server clock has caught up.

---

## Fixed sessions — tag `Mobile app: Fixed sessions`

AirBeam fixed (roof-mounted) sessions — the AirBeamMini path this project is building.

> **Proposed, not in the spec yet:** `status=active|finished` on the list below — see
> [`SYNC.md` §5.2](./SYNC.md). The list is walked to its last page like the mobile one ([`SYNC.md` §3](./SYNC.md)).

| Method | Path | Query / body | |
|---|---|---|---|
| GET | `/api/v3/fixed_sessions` | `page`, `per_page` | list own sessions **[A]** |
| POST | `/api/v3/fixed_sessions` | JSON body (below) | **create AirBeamMini fixed session** |
| GET | `/api/v3/fixed_sessions/{uuid}` | — | show **[A]** |
| PATCH | `/api/v3/fixed_sessions/{uuid}` | partial JSON; empty `tag_list` clears tags | update **[A]** |
| DELETE | `/api/v3/fixed_sessions/{uuid}` | — | delete **[A]** |
| POST | `/api/v3/fixed_sessions/{uuid}/finish` | — | decommission, stamps `finished_at` **[A]** |
| GET | `/api/v3/fixed_sessions/{uuid}/measurements` | `sensor_name` (req), `start_time`, `end_time` | read **[A]** |
| POST | `/api/v3/fixed_sessions/{uuid}/measurements` | **binary** (below) | upload |

**Create body** — required: `uuid`, `title`, `latitude`, `longitude`, `contribute`,
`device { mac_address, model, name? }`, `streams[] { sensor_name, unit_symbol }` (min 1).
Optional: `is_indoor` (default false), `time_zone` (IANA — **required for indoor sessions**, which send
placeholder coords `200, 200`; otherwise derived from lat/lng).

- `device.mac_address` is "any stable device id — not necessarily a hardware MAC". Clients must send the id
  from the advertised name (rewrite fix pending) — see [Devices](#devices--airbeam-management-proposed-to-be-2026-12-11-not-in-the-spec-yet).
- Shipped app versions may still send the device object under the key `airbeam`.

**`201` response:**

| Field | Meaning |
|---|---|
| `session_token` | Bearer token **for the AirBeam's own measurement uploads** — the app passes it to the device over BLE |
| `streams[].sensor_type_id` | compact numeric id the device puts in each binary frame |
| `streams[].sensor_name` | e.g. `AirBeam-PM2.5` (canonical type, not the `AirBeamMini-…` request name) |
| `share_url` | `<host>/s/<token>` — **append `?sensor_name=<stream>` before sharing**, the link only resolves with it |
| `location` | legacy alias of `share_url`, kept indefinitely for shipped builds — new clients use `share_url` |

Creating the same `uuid` **concurrently** yields one session and both callers get it; a `uuid` that
already existed is `session_uuid_taken` (409) — stop retrying, continue with the existing session.

---

## Explore map — tag `Mobile app: Explore map`

*Added to this doc 2026-10-22.* One public endpoint (`security: []`, no auth) behind the Explore tab.

| Method | Path | Query | |
|---|---|---|---|
| GET | `/api/v3/explore/map` | `west`, `east`, `south`, `north`, `zoom` (all req), `sources`, `measurement_types` | active fixed sessions + gov stations in a viewport, clustered **[A]** |

- **Content:** active, outdoor, public **AirBeam fixed sessions** and **government stations** (EPA) —
  never mobile sessions.
- **Viewport:** `west > east` when it crosses the antimeridian. `zoom` = the map's zoom **rounded to a
  whole number** (0–22).
- **Filters:** `sources` = comma-separated `airbeam,government`; `measurement_types` = comma-separated
  `Particulate Matter,Nitrogen Dioxide,Ozone,Temperature,Humidity`. Omitted/empty = all. An unknown value
  is `400 validation_error` (with `fields`). An item is returned when it measures **any** selected type.
- **Clustering is server-side.** The viewport is snapped outward to whole grid cells (so off-screen
  items can come back); items sharing a cell become one `cluster`, a lone item stays a `station`.
  From **zoom 16** nothing is clustered. The client renders what it gets — no client clustering.
  The app sends its map zoom **minus `CLUSTER_ZOOM_OFFSET` (1)** (`ExploreMapApi`), so markers that
  would overlap on screen cluster too; on the map nothing is clustered from zoom 17.

**`200`:** `{ items: [...] }`, each item discriminated by `type`:

| `type` | Fields |
|---|---|
| `station` | `uuid` (session uuid for AirBeam, station uuid for gov), `source` (`airbeam`/`government`), `title`, `provider` (AirBeam: owner's username; gov: agency name, e.g. `US EPA AirNow`), `latitude`, `longitude`, `streams[]` (≥ 1, see below) |
| `cluster` | `latitude`, `longitude` (mean of members), `count` (≥ 2), `value?` (mean of members' values) |

*Changed on experimental 2026-10-29:* a station's `last_measured_at`, `measurement_types[]` and
`value?` were replaced by **`streams[]`** — one entry per **selected** type the item reports, catalogue
order: `stream_id`, `sensor_name`, `measurement_type`, `unit_symbol`,
`last_measurement { value, time }`.

- `stream_id` = `streams.id` (AirBeam) or `station_streams.id` (gov) — two tables, so unique only
  within a `source`. It is the key to the public stream-detail endpoints (see *Explore session
  details* below).
- `last_measurement` is never null (a stream without a reading is left out). `value` is an **integer**
  (rounded, as the map draws it); AirBeam: last hourly average (newest reading while there's none
  yet); gov: newest reading. `time` = epoch **ms, true UTC**. Temperature is **Fahrenheit**.
- Every stream always carries its value, so the client — not the server — decides when to show one
  (exactly one type selected). A cluster still carries `value` only for exactly one selected type.

**Each filter = exactly one sensor per source** (BE `Explore::Parameters::CATALOGUE`,
HabitatMap/AirCasting PR #1247, read 2026-10-22):

| `measurement_type` | AirBeam sensor | Government sensor |
|---|---|---|
| Particulate Matter | `AirBeam-PM2.5` (any model spelling: `AirBeamMini-PM2.5`, `AirBeam3-PM2.5`, …) | `Government-PM2.5` |
| Nitrogen Dioxide | — | `Government-NO2` |
| Ozone | — | `Government-Ozone` |
| Temperature | `AirBeam-F` | — |
| Humidity | `AirBeam-RH` | — |

So "Particulate Matter" is **PM2.5 only** — PM1/PM10 are never mixed in. The spec's "several streams
of the type: their mean" only covers a government station with a duplicated stream. A station's
`value` is therefore always one known sensor's reading, colourable by that sensor's thresholds.
**Clusters are colour-coded** (*2026-12-07*, matching the web map; used to be a plain blue dot) by
their `value` when exactly one type is selected. A cluster carries no `sensor_name`, so the client
colours it by the selected type's **threshold family** (`MeasurementType.thresholdSensor`, see
`DOMAIN_KNOWLEDGE.md` → *Explore map*).

**No thresholds or level in the response** — colouring is the client's job, from the user's
local thresholds (`DOMAIN_KNOWLEDGE.md` → *Explore map*). Each stream's own `sensor_name` is the
threshold key and its `unit_symbol` the label unit, so the client keeps **no** copy of the catalogue
above (it used to: `sensorNameFor`, hardcoded units — removed 2026-11-05).

### Explore station details — `GET /api/v3/explore/stations/{uuid}` [A]

*Contract from the BE team 2026-10-30; live on experimental, swagger re-read 2026-11-05.*

Public (`security: []`), like `/explore/map`. Keyed by the map station's `uuid` (session uuid for
AirBeam, station uuid for gov — never overlap, so no `source` needed); one call returns the whole
details header, so the details route only needs the `uuid`.

```json
{ "uuid": "0b7e…", "source": "airbeam", "title": "Home AirBeam Garden", "provider": "jane",
  "latitude": 40.1, "longitude": -73.2, "time_zone": "America/New_York", "is_active": true,
  "device_model": "AirBeamMini", "share_url": "https://aircasting.org/s/ab12c",
  "streams": [ { "stream_id": 35404, "sensor_name": "AirBeam-PM1",
                 "measurement_type": "Particulate Matter", "unit_symbol": "µg/m³",
                 "update_frequency": "1 minute",
                 "last_measurement": { "value": 8, "time": 1793282400000 },
                 "last_24h": { "min": 3, "max": 10 } } ] }
```

- **Every stream** of the station (not only the map's filter chips), catalogue order then by sensor
  name. Two streams can share one `measurement_type` (PM1/PM2.5), so key by `stream_id`/`sensor_name`.
- `sensor_name` as in `/api/sensors` (e.g. `AirBeam-PM1`, `Government-Ozone`); resolve thresholds
  through `threshold_sets` aliases anyway. `unit_symbol` is the display unit (temperature °F).
- **A station that stopped reporting still answers**, with `is_active: false`:
  `last_measurement` is **null** if the stream never reported (else `time` = epoch ms, true UTC,
  possibly days old), `last_24h` is **null** if nothing came in 24 h (min/max from raw readings).
  Client keeps both nullable so one quiet stream doesn't fail the whole screen.
- `device_model` required but **null** for gov and for an AirBeam with an unrecognised model.
- `share_url` **may be absent** (gov station without a token) → "not shareable". Append
  `?sensor_name=<stream>` before sharing; `/s/…` = AirBeam, `/g/…` = gov.
- `time_zone` = station's IANA zone; `update_frequency` = display text (`1 minute` / `1 hour`).
- `404` → `{ error_code: "not_found", message }`.
- `stream_id` still keys the per-stream endpoints below (graph data).
- `time_zone` feeds the graph (below). Unused by the client so far: `is_active`, `share_url`,
  `update_frequency`.

### Explore station graph — `GET /api/v3/explore/stations/{uuid}/measurements` [A]

*`[ALPHA]` in swagger; read and verified live on experimental 2026-11-05.* Public (`security: []`).
The station details graph's data source — replaces the per-stream `Web app:` endpoints below for it.

| Query | |
|---|---|
| `sensor_name` (req) | as `streams[].sensor_name` of the station detail, e.g. `Government-Ozone` |
| `start_time`, `end_time` (opt, together) | epoch ms, **true UTC**; `end − start ≤ 12 h` (exactly 12 h is accepted) |

- `200` → `[{ time, value }]`, **oldest first**, `time` = epoch ms **true UTC** (not local-as-UTC, unlike
  `fixed_streams`/`station_streams`), `value` = raw float.
- No window → last **6 h anchored on the station's last reading** (verified: newest `time` ==
  `last_measurement.time` of the detail), so a quiet station still answers.
- **Both bounds inclusive** (verified): a reading exactly on a shared boundary comes back in both
  adjacent windows — end the older window 1 ms before the newer one starts.
- `400 validation_error` — missing `sensor_name`, half a window, `end ≤ start`, window > 12 h
  (`fields.end_time[].code = window_too_long`, `params.max_ms = 43200000`).
- `404 not_found` — unknown/private station **or** no stream with that `sensor_name`.
- Client: 24 h = two 12 h windows ending at the stream's `last_measurement.time`
  (`NetworkStationMeasurementsRepository`).

### Explore session details — public stream endpoints

There is still no `Mobile app:` endpoint that reads a public fixed session or gov station by `uuid`
(`/api/v3/fixed_sessions/{uuid}` is auth'd and own-sessions-only). Details go **per stream**, via the
map's `stream_id`, to two public (`security: []`) endpoints tagged `Web app:`:

| Method | Path | For `source` |
|---|---|---|
| GET | `/api/v3/fixed_streams/{stream_id}` | `airbeam` |
| GET | `/api/v3/station_streams/{stream_id}` | `government` |

Same `200` shape for both (read 2026-10-29):
- `stream` — `active`, `title`, `latitude`, `longitude`, `profile` (owner / agency), `sensor_name`,
  `unit_symbol`, `update_frequency` (`"1 minute"`, `"1 hour"`), `last_update` (ISO, nullable),
  `session_id`, `start_time`, `end_time` (ISO), and the **server's** thresholds `min`·`low`·`middle`·
  `high`·`max`.
- `measurements[]` — `{ time, value }` for the **last 2 days**, `value` a float. **Ordering:** spec
  says newest first; live gov data comes **oldest first** — sort client-side, don't trust either.
- `stream_daily_averages[]` — `{ date: "YYYY-MM-DD", value: int }`, last 3 full calendar months.
- **Times here are local-as-UTC** (the station's wall clock encoded as a UTC epoch / ISO string) —
  unlike the map's `last_measurement.time`, which is true UTC. Use the map's time for "N min ago".
- `404 not_found` — unknown id, or (gov) a stream with no measurements.

Longer ranges: `GET /api/v3/fixed_measurements?stream_id&start_time&end_time` (AirBeam, epoch ms) and
`GET /api/v3/{fixed,station}_stream_daily_averages?stream_id&start_date&end_date`.

- `stream.sensor_name` is the **raw model spelling** (`AirBeamMini-PM1`, verified live 2026-10-30), not
  the canonical `AirBeam-PM1` — resolve it via `threshold_sets` `aliases` before any threshold lookup.
- `stream.session_id` (AirBeam) = legacy `sessions.id` — the key to the deprecated session endpoint below.

**All of a session's streams (AirBeam only):** `GET /api/fixed/sessions/{session_id}/streams.json?measurements_limit=N`
(public, tag `Mobile app: Fixed sessions [DEPRECATED]`). Returns `title`, `username`, `is_indoor`,
`latitude`/`longitude`, `notes[]` and **every** stream — incl. PM1/PM10, which Explore's catalogue never
sends — each with `stream_id`, raw `sensor_name`, `measurement_short_type`, `sensor_unit`, server
thresholds and `measurements[]`. Verified live 2026-10-30 (session 30277: `AirBeamMini-PM1` +
`AirBeamMini-PM2.5`). This is what legacy `SearchFollowViewModel` loads
(`ActiveFixedSessionsRepository.getSessionWithStreamsAndMeasurements`). Chain from the map:
`stream_id` → `fixed_streams/{id}` → `stream.session_id` → this endpoint. No gov equivalent; there is no
endpoint that lists a gov station's streams by station `uuid`.

**Other endpoints the details screen touches (read 2026-10-30):**

| Action | Endpoint | Notes |
|---|---|---|
| Default thresholds / "Reset to default" | `GET /api/v3/threshold_sets` (public, `Mobile app: Thresholds`) | One entry per **parameter** (canonical `sensor_name`, e.g. `AirBeam-PM2.5`) with `aliases[]` (every model spelling) and `thresholds {very_low, low, medium, high, very_high}`. **Defaults only** — per-user edits are not stored by the server; the spec says a client keeps its own overrides. `Government-PM2.5` is an alias of `AirBeam-PM2.5` (0·9·35·55·150). |
| Threshold alerts (bell) | `GET/PUT /api/v3/fixed_sessions/{uuid}/threshold_alerts` | See *Threshold alerts* below. |
| Export, AirBeam | `GET /api/sessions/export_by_uuid.json?uuid&email` | Public; emails a CSV. |
| Export, gov | `GET /api/v3/station_streams/export?station_stream_ids[]&email` | Public; emails a CSV; ≤ 100 stream ids. |
| Share | `POST /api/short_url` | Shortens a same-host web URL (e.g. `…/fixed_map?…`). There is no endpoint that returns a public session's share link. `share_url` exists only on own sessions (`fixed_sessions/{uuid}`). |
| Favourite | — | No endpoint. Legacy "follow" was **local only** (`SessionFollower` sets `followedAt` in the local DB). |

---

## Threshold alerts — tag `Mobile app: Threshold alerts` [A] (*added 2026-12-11*)

Replaces the legacy `/api/fixed/threshold_alerts` (now tagged *[DEPRECATED]*). Bearer auth.

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v3/fixed_sessions/{uuid}/threshold_alerts` | The caller's alerts on one fixed session, one entry per stream that has any, sorted by `sensor_name`. Own session or someone else's public one; a private one of someone else is `404`. |
| PUT | same | **Full replace** of the caller's alerts on the session; returns them as now stored. |
| GET/PUT | `/api/v3/stations/{uuid}/threshold_alerts` | Same, on a **government station** (`uuid` as Explore gives it). Streams named as on `/api/v3/explore/stations/{uuid}`: `Government-PM2.5`, `Government-NO2`, `Government-Ozone`. Never visible on the legacy endpoints. |

Entry: `{ sensor_name, above, below }`; `above` / `below` = `{ threshold_value, frequency }` or `null`
(no alert that way). `frequency` is a **cooldown in hours**, `1` or `24` — at most one email per that
many hours, not an averaging window. Alerts have **no ids**: a stream is addressed by `sensor_name`.

PUT body `{ "alerts": [ … ] }`: a stream left out, or a direction sent `null` / omitted, loses that alert;
`{"alerts": []}` removes them all. An unchanged alert is updated in place, so re-saving doesn't reset its
cooldown. Validation (`400`, `fields` keyed by array index): `below.threshold_value` must be `<`
`above.threshold_value` (`too_large` with `max`); `sensor_name` must be a stream of the session
(`not_found`) and appear once (`duplicate`). `503 try_again_later` + `Retry-After` while a concurrent save
by the same user holds the lock — retry the same body. No `timezone_offset` any more.

The legacy endpoints list and delete only `above` alerts, so a client still on them can't see or remove a
`below` one. App: `data/network/ThresholdAlertApi.kt` (path picked by `DataSource`) → `alerts/ThresholdAlerts.kt`.

## Devices — AirBeam management (*proposed to BE 2026-12-11, not in the spec yet*)

For the Settings → AirBeam management screens. "Connected", battery, memory and clear-storage come
over BLE; the backend only lists devices and renames them. A device appears once a session
create registers it — no register endpoint, no delete (not in the design).

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v3/devices` | The user's **AirBeams** (exclude Phone Microphone): `mac_address`, `model`, `name`, `last_used_at` |
| PATCH | `/api/v3/devices/{mac_address}` | `{ name }`; empty name resets it to the default. Max length TBD |

- **Identifier** = `mac_address` = the id from the advertised name (`24587CACA6B4`); see
  [`DOMAIN_KNOWLEDGE.md` → Device identity](./DOMAIN_KNOWLEDGE.md). BE to match it case-insensitively.
- **`name` is a user setting.** Session create ignores `device.name` (old apps keep sending the
  session title — harmless). Default name = `<model>:<mac_address>`, e.g. `AirBeamMini:24587CACA6B4`,
  the same string the device advertises and legacy stores as `sensor_package_name`. Set on first
  registration, on reset, and by the migration over existing rows (which hold session titles).
- **`last_used_at`** = latest measurement time, UTC epoch, nullable; kept on the device row, not
  computed per request.
- **Migration** must also merge rows that are one AirBeam under different ids (see the rewrite note in
  Device identity) and fix `model`, which legacy hardcoded to `AirBeamMini` — derive it from the
  streams' `sensor_package_name`, and let later creates update it.

## App configuration — tag `Mobile app: App configuration`

*Added 2026-10-29.* Public (`security: []`), no auth.

| Method | Path | Query | |
|---|---|---|---|
| GET | `/api/v3/app_config` | `locale` (opt: `en-US`,`en-GB`,`es`,`fr`,`de`,`pt`,`it`) | translated link lists for Settings › Help and Home "Learn more" |

- **Any `locale` is accepted** (verified: `en`, `pl` → `200`, served as `en-US`). Response `locale` = what was actually served.
- `help[]`, `aircasting_actions[]`: `{title, url}`, in display order. Used by Settings › Help (`HelpRepository`).
- `learn_more[]`: `{post_slug, title, category?, url, thumbnail_url?}`. Thumbnail is 192×192 WebP, render as-is.
  Send `post_slug` as GA4 event param on show/tap and as `ac_post` on the outbound link — never recompute it. **Not integrated yet.**
- Client sends `Strings.contentLocale` (the active UI language), not the system locale — keeps server copy in the UI's language.
  Also in docs/BACKEND_ENDPOINTS.md, change the "Learn more" gap (row at line 175, gap #4) to say it's now served by /api/v3/app_config.

---

## App configuration — tag `Mobile app: App configuration`

*Added to this doc 2026-10-29.* One public endpoint (`security: []`, no auth): translated link lists the
app renders instead of hardcoding them.

| Method | Path | Query | |
|---|---|---|---|
| GET | `/api/v3/app_config` | `locale` (opt: `en-US`, `en-GB`, `es`, `fr`, `de`, `pt`, `it`) | link lists for Settings › Help and Home "Learn more" |

- **Any `locale` is accepted.** Verified 2026-10-29 on experimental: `en`, `pl` → `200`, served as `en-US`.
  Response `locale` = what was actually served; `default_locale` = what untranslated strings fall back to.
- **Client sends `Strings.contentLocale`** — the language the UI is actually rendered in, not the system
  locale. Lyricist falls back to English for languages we don't ship, so sending the system locale would
  mix e.g. German link titles into an English screen.
- `help[]`, `aircasting_actions[]`: `{ title, url }`, **in display order**. Rendered by Settings › Help
  (`AppConfigApi` → `NetworkHelpRepository` → `HelpViewModel`). Not cached — fetched on each visit.
- `learn_more[]`: `{ post_slug, title, category?, url, thumbnail_url? }`, in display order. `thumbnail_url`
  is already 192×192 WebP — render as-is. Send `post_slug` as the GA4 `post_slug` event param on show/tap
  and as `ac_post` on the outbound link, so mobile taps join the web banner's series; **never recompute it**
  from `url`. **Not integrated yet** (needs an image loader and analytics).

---

## Binary measurement upload

Both `POST .../measurements` endpoints take a raw binary body. Same envelope, **different frame size**.

```
0          2     uint8[2]     Magic bytes: 0xAB 0xBA
2          2     uint16 BE    Measurement count N
--- repeated N times ---
+0         4     uint32 BE    Unix timestamp (seconds, UTC)
+4         1     uint8        sensor_type_id (from session creation)
+5         4     float32 BE   Sensor value
+9         8     float64 BE   Latitude      } MOBILE ONLY
+17        8     float64 BE   Longitude     } MOBILE ONLY
--- end repeat ---
4+N*F      1     uint8        XOR checksum of all preceding bytes
```

| | Fixed | Mobile |
|---|---|---|
| frame size `F` | **9 bytes** | **25 bytes** (adds lat/lng) |
| max frames | **6000** | **3000** |
| max body | **54005 B** | **75005 B** |

Shared rules:

- **Resends are free** — a frame whose `(stream, timestamp)` is already stored is skipped, no duplicate,
  aggregates don't double-count. Mobile also dedupes *within* one payload (first occurrence wins) and
  ignores order, so chunk however you like.
- **Time sync:** an empty body returns `200` immediately; read the current server time from the
  **`X-Server-Time`** response header (Unix epoch, UTC).
- **Timestamps** carry no milliseconds and must sit between 2020-01-01 UTC and 24 h ahead of server time.
  Fixed *drops* out-of-range frames silently (`200`, rest still stored); mobile *rejects* them
  (`invalid_epoch`).
- **Finished sessions still accept a backlog:** frames at or before `finished_at` are stored, later ones
  dropped — and the response is `200` either way, so a straddling batch looks identical to a clean one.
  **Read `finished_at` on the session to know.**

### ⚠️ Gotchas for whoever writes the uploader

The two uploads look symmetric and are not. Three traps, in the order they bite:

1. **`200` does not mean "everything landed."** It means "nothing was malformed." Frames can be
   dropped individually and still answer `200` — see 2 and 3. Don't treat the response as an ack
   for the batch; a client that clears its outbox on `200` can lose measurements silently.
2. **Out-of-range timestamps diverge.** A frame with epoch 0, before 2020-01-01 UTC, or more than 24 h
   ahead of server time is **silently dropped by fixed** (`200`, the rest of the payload is stored) but
   **rejected by mobile** (`400 invalid_epoch`). So the same clock bug surfaces as data loss on one path
   and a hard failure on the other. *We don't pre-check this client-side* — see outbox rule 3.
3. **A batch straddling `finished_at` is indistinguishable from a clean one.** Frames at or before
   `finished_at` are stored, later ones dropped, response `200` either way, with no count of what was
   kept. The only way to know is to **read `finished_at` off the session** and partition locally before
   sending.
   *Mobile:* defused once the client sends its own `finished_at` — see outbox rule 2 below.

Everything else is forgiving: resends are free, so retry on any transport error rather than trying to
reason about what got through.

### Our outbox — the local `pending_uploads` table

Upload state is **not** stored on `measurements`. It lives in a separate outbox table holding only
keys — `pending_uploads(stream_id, time)`, composite FK → `measurements` `ON DELETE CASCADE`. Each
measurement is stored once, in `measurements`; an outbox row is just "this one hasn't reached the
server yet". Written by `MeasurementRepository.insertRecorded`, read via `UploadOutbox.pending`,
cleared via `UploadOutbox.acknowledge` (a `DELETE` — the data row is untouched; `measurements` stays
insert-only, per `DOMAIN_KNOWLEDGE.md` rule #4). The traps above shape how it may be used:

1. **Only data recorded on this phone is enqueued.** Fixed sessions are uploaded by the AirBeam itself
   (with `session_token`) — except storage sync (AB3 / Mini V1 / Mini V2), which uploads what it reads off the device
   with the 9-byte fixed frame and the user token — not through this outbox, see
   [`airbeam/03-storage-sync.md`](./airbeam/03-storage-sync.md); downloaded, followed or Explore-saved sessions belong to the server (often
   another user). Those paths call `insertAll`, which never touches the outbox — so the safe default is
   "not uploaded". Only the recording path calls `insertRecorded`, which stores **and** enqueues in one
   transaction, enqueuing only rows actually newly stored (an `OR IGNORE`-skipped duplicate was
   enqueued when first recorded). Every enqueued mobile measurement already has a location — it is
   stamped at insert with a last-known-location fallback (`DOMAIN_KNOWLEDGE.md` §3) — so the uploader
   never invents one.
2. **Acknowledged means "accepted in a `200` batch", not "stored".** See trap 1. So it is only truthful
   if the uploader **never sends a frame the server will silently drop**:
   - **The client owns `finished_at`** (trap 3) — *decided 2026-10-16; the BE change landed 2026-10-19.*
     Stopping is a user action: the app stores the stop locally (`sessions.end_time`) and sends that same
     instant to `POST .../finish`. Every recorded frame is stamped by the same phone clock at or before
     `end_time`, so none can land after `finished_at` — **upload and `/finish` may happen in any order**,
     and the uploader never reads `finished_at` back. (With server-side stamping, a phone clock running
     ahead of the server's would silently drop the last frames; sending our own time removes that.)
3. **No client-side clock checks** (trap 2) — *decided 2026-10-16.* Phone clocks are network-synced,
   and the legacy app never checked timestamps against server time without trouble. So the uploader
   doesn't sync the clock or filter frames by the server's bounds. If a broken clock ever produces an
   `invalid_epoch` batch, the request throws like any other failure, the rows stay queued, and the
   error is surfaced to the user and to crash reporting — a visible stuck upload, not silent loss.
4. **Track per row `(stream_id, time)`, never a time cursor.** Mini V2 reconnect-sync backfills
   *older* timestamps after newer ones were already uploaded; a per-session "uploaded up to T" cursor
   would treat them as done and lose them.
5. **Retry is otherwise blind and safe.** On transport errors, timeouts and `5xx`, leave the outbox
   rows in place — they go out again next pass. Resends are deduped server-side on
   `(stream, timestamp)`. State lives in SQLite, so it survives process death.

### Notes outbox — `notes.remote_id` (*added 2026-11-26*)

A note written on the phone is stored at once with `remote_id = NULL`; that NULL is its outbox entry
(`NoteOutbox`: `pending` oldest first, `markUploaded` stores the server `id`). `MobileSessionUpload` runs
`MobileNoteUploader` **after** the session exists on the server and **before** `/finish`, one POST per note;
a failure throws, the notes already sent keep their id, the rest wait for the next pass. The note's `date`
is its time on the **session's** wall clock, whole seconds (`2026-10-19T10:00:00`). The upload loop takes
sessions with note changes as their own input (`sessionsWithNoteChanges`) and sends them without the
batching wait, even when no measurement is queued. Duplicates on a lost response: see "Add-note body" above.

Edits and deletes (*added 2026-11-26*) live in the same row: `edited` (text changed since the server got
it) and `deleted` (a tombstone, hidden from every list). Each pass sends creates, then PATCHes
(`{ text }`), then DELETEs, then purges the row. Two races are covered by that order and by comparing
texts: an edit made while the create's POST was in flight leaves `edited` set (`markUploaded` clears it
only if the row still has the text it sent), and a delete made then is a tombstone that has a server id
once the POST lands, so it gets its DELETE. A tombstone that never reached the server is purged with no
request. `404` on PATCH or DELETE (deleted on the web meanwhile) counts as done, so it can't block
`/finish` forever.

Edits and deletes also work on **finished** sessions (*2026-11-27*). The same pass handles them: its
streams already have `sensor_type_id`s, so there is no create, and `is_finished_on_server` skips `/finish`.
Only the PATCH and DELETE requests go out (`MobileSessionUploadTest`).

### When the uploader runs — *decided 2026-10-19*

**Upload is not sync.** v3 has no `sync_with_versioning`, so nothing server-side decides what to upload;
the outbox does. Mobile measurements go up **live, during recording** (new — the legacy app uploaded a
session whole, after stop). Reconciliation (server deletes, downloads) is a separate, later feature.

The trigger is **local data**, not a list of events. Work = a mobile session with `pending_uploads`
rows, or one with `end_time` set and `is_finished_on_server = 0`. One loop in `commonMain` observes both
(two queries) and, per pass, runs `MobileSessionUpload.upload(uuid)` (create once → batches → `/finish`
once) for each such session:

1. No work → idle (no timer runs).
2. A stopped session not yet finished on the server, or one with a note change (new, edited, deleted) →
   drain **now** — no caller has to remember to flush. A note is a one-off user action expected on the
   web right away; batching it bought nothing and held edits back ~60 s (*fixed 2026-11-27*).
3. Only rows of still-recording sessions → wait **N = 60 s**, then drain (≈300 frames at 5 streams × 1 Hz;
   radio wakeups, not bytes, drive battery cost).
4. Failure → exponential backoff (e.g. 30 s … ~10 min), reset on success. Heals the future-`finished_at` `400`.

React to state in our DB; call imperatively only for OS events. The loop is started once, in `initKoin`
(`startUploadLoop`), and runs for the life of the process.

**Platform backstop** (`UploadBackstop.schedule()`), called when the app goes to background — the process
may die with work left. Both run one `MobileUploadLoop.drainOnce()`, which shares a `Mutex` with the loop
so the two never upload side by side:
- **Android:** `WorkManagerUploadBackstop` — unique one-off work (`"mobile-upload"`, `KEEP`),
  `NetworkType.CONNECTED`, WorkManager's own backoff via `Result.retry()`. Hook: `ProcessLifecycleOwner`
  `ON_STOP` in `AircastingApp`. Replaces the legacy `ConnectivityReceiver`. No periodic work — one-off work
  persists (process death, reboot) until it succeeds.
- **iOS:** `IosUploadBackstop` — no WorkManager equivalent; one drain inside `beginBackgroundTask` (~30 s).
  Hook: `scenePhase == .background` in `iOSApp.swift`. **Known limit:** after a force-quit, pending uploads
  wait for the next launch — delayed, never lost (SQLite).

While recording, the process is alive on both platforms (Android foreground service, iOS
`bluetooth-central`), so the live path needs no platform scheduler.

### Error codes

All v3 errors share `{ error_code, message, fields? }` (`fields` only when the request shape is wrong).

| `error_code` | HTTP | Client should |
|---|---|---|
| `unauthorized` | 401 | re-authenticate |
| `session_not_found` | 404 | — |
| `validation_error` | 400 | don't retry unchanged |
| `session_uuid_taken` | 409 | stop retrying, use the existing session |
| `unsupported_sensor_type` | 400 | unknown sensor; on upload = re-read the session's streams and resend |
| `payload_too_short`, `invalid_magic_bytes`, `empty_measurement_count`, `payload_size_mismatch`, `invalid_checksum`, `invalid_epoch`, `invalid_value`, `invalid_location` | 400 | malformed payload — fix it |
| `payload_too_large` | 413 | nothing stored — resend in smaller batches |
| `try_again_later` | 503 | retry after `Retry-After` (seconds) |
| `internal_error` | 500 | retry with backoff |

---

## `Web app:` v3 reads (not ours, for orientation)

`GET /api/v3/fixed_streams/{id}` · `/fixed_measurements?stream_id&start_time&end_time` ·
`/fixed_stream_daily_averages?stream_id&start_date&end_date` · `/station_streams/{id}` ·
`/station_streams/export?station_stream_ids[]&email` · `/station_measurements?station_stream_id&…` ·
`/station_stream_daily_averages?…` · `/timelapse?q`.

"Station" = government (EEA/EPA) data in the newer model.

---

## Still **not** on v3

No v3 equivalent yet — these stay on legacy `/api` paths (but authenticated with **bearer**, see *Auth*):

- **Account & auth** — `GET/POST/PATCH /api/user.json`, `POST /api/user/settings`,
  `POST /api/user/delete_account_send_code` · `_confirm`, `POST /users/password.json`
  (see *Account update* below)
- **CSV export** — `GET /api/sessions/export_by_uuid.json`

### Account update — `PATCH /api/user.json`

New in the spec (2026-10); **not in the legacy app**, which had no way to edit the account.
Bearer auth. Every field is optional — send only what changes:

```json
{ "user": { "username": "…", "email": "…",
            "password": "…", "password_confirmation": "…", "current_password": "…" } }
```

- `email` is applied immediately (no confirmation step).
- `password` requires both `password_confirmation` (must match) and `current_password`;
  `current_password` is needed **only** when changing the password.
- **200** → the full user, same shape as `GET` (incl. `authentication_token`).
- **The token survives a password change** (live-verified on experimental, 2026-10-27): the 200
  carries the same `authentication_token`, and the old token still authenticates afterwards. So
  the client can ignore the token in the response and keep the stored one.
- **422** → `{ error_code, message, fields }` for a validation error, a wrong `current_password`,
  **or an empty update** ("nothing to change"). Unlike sign-up's 422, the spec promises no flat
  per-field keys here — decode `fields`: each key maps to a **list** of `{ code, message, params? }`,
  e.g. `"current_password": [{ "code": "invalid", "message": "is invalid" }]`,
  `"password": [{ "code": "too_short", …, "params": { "min": 8 } }]`. Switch on `code`, fall back
  to `message` for unknown codes. `fields` can be absent (e.g. the empty-update case) — then show
  the top-level `message`.
