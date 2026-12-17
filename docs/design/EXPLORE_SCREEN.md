# Explore Screen — Design Reference

> **Purpose.** Structure and behaviour of the redesigned **Explore** tab, so planning doesn't need
> to re-read Figma every time. Figma stays the source of truth for pixels/tokens — re-fetch with
> `get_screenshot` / `get_design_context` using the node-ids below.
>
> **File:** Figma "Air Casting app re-design" — fileKey `8AQfUtkIu9qgd4CAVNPbXB`
> **Captured:** 2026-10-23

---

## Figma URLs (source of truth)

| What | node-id | URL |
|------|---------|-----|
| **Map section** (4 states) | `1717:1733` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1717-1733 |
| **Filters bottom sheet** | `780:1663` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=780-1663 |
| **Session details** (tap a station) | `1839:1551` | https://www.figma.com/design/8AQfUtkIu9qgd4CAVNPbXB/Air-Casting-app-re-design?node-id=1839-1551 |

---

## Session details (captured 2026-10-29)

Full screen, **no bottom nav**. Frames: chart (`693:1565`), map (`693:1735`, `693:1925`), map with a
point tooltip, map full-screen; app-bar variants "already in favourites" (`872:7751`, filled heart) and
"notification active" (`859:7445`, ringing bell).

Top → bottom:
- **App bar:** back · export · share · favourite (heart) · threshold alert (bell+).
- **Badges:** source (`AIRBEAM FIXED` / gov) + level of the selected stream's NOW value (`Moderate`).
- **Title**, "Location name", meta row `Outdoor · AirBeam Mini · 1 min ago`.
- **Stream chips** (`PM 1`, `PM 2.5`) — pick the stream everything below shows.
- **Stats:** `NOW` · `MIN. 24H` · `MAX. 24H`, each value with a level dot + unit. (Frame 1 and 3 label
  the third one `MIN. 24H` — a design typo; frame 2 says `MAX. 24H`.)
- **Graph | Map** segmented toggle.
  - *Graph:* line over threshold-coloured bands, x-axis labelled at the visible edges only (start/end time) on every graph, tap → tooltip (`01:00 · 13 µg/m³`). Times are `HH:mm` (`h:mm AM` in US Regional format) for fixed sessions and stations; mobile and microphone sessions add seconds (`HH:mm:ss`).
    Graph frame `720:867`: full-bleed, 406 dp plot. Bands use the bright palette (red `#E85E60`,
    orange `#FCA443`, yellow `#FDD961`, green `#96D788`; not Figma variables) — since 2026-11-18 that
    is the app-wide AQ palette, `AqPalette` via `LocalAqColors`, for both themes. Tooltip = `Background` card with `M3/Elevation Light/1`, time in Label Small, level
    dot + value in Title Small Emphasized + unit; white 1 dp guideline; 12 dp `Primary Container` dot.
  - *Map:* track of coloured points + expand-to-full-screen button.
- **Threshold slider** (5 handles, e.g. 0·12·32·55·150) + `Reset to default`.

Endpoints: `API_V3.md` → *Explore session details*.

### Decisions (2026-10-30)

- **Missing fields:** build with what the API gives, and hide what it doesn't. Raise the gaps below
  with the BE in parallel.
- **Map tab:** keep it as a **stationary** map showing one marker at the station's location, at a
  fixed zoom (level to be picked against legacy). There is no track, because a fixed session doesn't move.
- **Thresholds:** colour with the user's **local** thresholds, the same as the Explore map. Defaults
  and server-side thresholds (`threshold_sets`) come in a later slice, together with the graph.
- **Navigation:** ~~the route carries the tapped station's data~~ — superseded 2026-10-30 by the BE's
  `GET /api/v3/explore/stations/{uuid}` (`API_V3.md` → *Explore station details*). The type-safe route
  carries **only the `uuid`**; the details ViewModel fetches the rest. Still no shared in-memory cache
  of the last map response.
- **Indoor/outdoor:** always "Outdoor". Explore only returns outdoor sessions.

### Design ↔ data

**Provided as-is**
- Source badge ← map `source`. Title ← map `title`. Owner/agency ← map `provider`.
- "N min ago" ← map `last_measurement.time` (true UTC).
- NOW value + unit ← map stream `last_measurement.value`, `unit_symbol`.
- Stream chips (only the types the map sent) ← map `streams[]`.
- Stationary map ← map `latitude`/`longitude`.
- 48 h of measurements and 3 months of daily averages ← `fixed_streams/{id}` / `station_streams/{id}`.
- Export ← `export_by_uuid.json` (AirBeam) / `station_streams/export` (gov). Both email a CSV.
- Threshold alerts ← `GET/PUT /api/v3/fixed_sessions/{uuid}/threshold_alerts` (bearer; was the legacy
  `/api/fixed/threshold_alerts` until 2026-12-11). **Built 2026-12-03:** the bell
  (`ThresholdAlertsAction`) shows on live AirBeam fixed stations and gov stations (*2026-12-11*,
  `/api/v3/stations/{uuid}/threshold_alerts`) for a signed-in user and opens the alerts
  screen (see `ACTIVE_SCREEN.md` → Set notification). Always the `notification_add` icon; the
  `notifications_active` state (frame 859:7445) would need the alerts fetched on each open — not built.
- Default thresholds for "Reset to default" ← `threshold_sets`.

**Derivable: needs work on our side**
- *Level badge + level dots:* value → band, via thresholds. The band lookup must go through
  `threshold_sets` `aliases`, because stream endpoints send raw names like `AirBeamMini-PM1`.
- *MIN / MAX 24 h:* compute from `measurements[]`. Sort it first (live order contradicts the spec),
  then cut a 24 h window ending at the newest point. **Open:** raw points or hourly averages?
  AirBeam NOW is an hourly average, but its raw points come every minute.
- *Graph:* sort the points and plot them **raw, not hourly**. The chart frame (`693:1565`) draws a
  dense, jagged line, so it shows every reading (AirBeam: 1-minute data, ~1 440 points per 24 h; gov:
  hourly). Axis labels come from local-as-UTC times, so format them as UTC and don't convert again.
  **Decided 2026-12-16:** opens on the full 24 h, zoomable and pannable from there (the frame's
  x-axis spans only ~8 h, 19:00–03:00).
  *Live follow:* while the view sits at the newest point, each new reading scrolls it along
  (`FollowNewestPoint`, as legacy); panned back into history, it stays put until scrolled to the end again.
  *Zoom:* pinch zooms in to at most 2 min (an active **mobile** session: 30 s, its readings are 1 Hz),
  but never past the zoom where the whole series fits. 
  *Tooltip* (*changed 2026-11-24*; `ScrubUntilPanController`, `canPan` = `VicoScrollState.maxValue ≥ 1 px`):
   **zoomed in**, a drag pans (from the system 8 dp slop) and never scrubs; **press and hold** shows the
   measurement, and pulling sideways from the hold pans the graph and hides the tooltip.
   **Fully zoomed out** there is nothing to pan: the tooltip shows on press and follows the finger
   across the whole width (the chart's slop is then 48 dp); scrolling the page hides it.
  A quiet station can send a series only seconds long, and that fits without any zoom. Vico throws
  if `maxZoom < minZoom`, so `MeasurementChart` uses `maxZoom = Zoom.max(Zoom.x(minVisibleSeconds), Zoom.Content)`.
  A series shorter than that limit therefore can't be zoomed.
- *Every stream of an AirBeam (PM1, PM10, and all types regardless of the active filter):* chain
  `fixed_streams/{id}` → `session_id` → deprecated `/api/fixed/sessions/{id}/streams.json`. This is
  what legacy does.
- *Every catalogue stream of a station regardless of filter (gov included):* re-query
  `/explore/map` with a tight bbox around the station, no `measurement_types`, zoom ≥ 16, and
  match it by `uuid`.
- *Device model (`AirBeam Mini`):* parse the model prefix of a raw `sensor_name` (`AirBeamMini-…`,
  `AirBeam3-…`) from the stream endpoint. Gov stations have no device, so show `provider` there.
- *"Location name":* reverse-geocode lat/lon on the device (Android `Geocoder` / iOS
  `CLGeocoder`, expect/actual).
- *Favourite:* local only, as in legacy follow. It needs a local table.
- *Share link:* build the web map URL and shorten it with `POST /api/short_url`. This needs the
  web app's URL format from the web team.

**Not provided: BE gap** *(first two: answered by `/explore/stations/{uuid}`, announced 2026-10-30)*
- A public "session/station by `uuid`" lookup returning all streams with ids, device model and
  address. Today this takes the chains above, one of them through a deprecated endpoint, and gov
  has no full-stream lookup at all.
- A public share URL for someone else's session (`share_url` exists only on own sessions).
- ~~Threshold alerts for **government stations**~~ — done: `/api/v3/stations/{uuid}/threshold_alerts`
  (2026-12-11); the bell shows on gov too.
- ~~Threshold alerts on **bearer** auth~~ — done: v3 alerts endpoints (2026-12-11).
- Server-side storage of the user's edited thresholds. `threshold_sets` is defaults only.

---

## Map screen

Chrome, top → bottom:
- **Search field** "Search by name or location" (search icon) + **filter icon button** (opens the sheet).
- **Active filter chips** row — one dismissible chip per applied filter, e.g. `Particulate matter ✕`,
  `Government ✕`. Hidden when nothing is filtered.
- **Map** — full bleed.
- **Bottom nav:** Home · Explore · Record · Active · My data. *(Differs from `HOME_SCREEN.md`, which
  had Favorites — newer design.)*

### Marker states

| Filter state | Station marker | Source |
|---|---|---|
| **Show all** / several parameters | Blue halo + white pill with source badge: `GOV` (dot) or `AIRBEAM` (AirBeam icon). **No value, no colour.** | frame 1 |
| **Exactly one parameter** (e.g. Particulate matter) | Halo + pill tinted by threshold level, pill shows value + unit: `6 µg/m³` (green), `12 µg/m³` (yellow), `23 µg/m³` (orange), `65 µg/m³` (red). AirBeam keeps its icon, gov a dot. | frames 2–3 |
| Server `cluster` item | Dot with a ring. With exactly one parameter selected it's tinted by the members' average `value`, using the parameter's threshold family (*changed 2026-12-07*, like the web map; was always plain blue). Otherwise plain blue. Lone `station` items in the **same** response keep their pill per the rows above — the server clusters per grid cell, so a response mixes both (live: zoom 10 over NYC = 18 stations + 1 cluster). Decided in `ExploreViewModel.toMarkers`. *Changed 2026-11-16: used to turn every item into a dot once any cluster was present.* | frame 4 |

**Cluster tap** (*2026-12-07*, mobile take on the web map's cluster popup; not in Figma yet):
- The first tap opens a **callout that grows out of the cluster** (like the web map): a pill whose
  first element is the cluster's own marker (`ClusterMarker`, 48 dp halo + 24 dp dot, the same
  composable the Android marker is drawn from), placed so it covers the tapped marker exactly
  (`Modifier.pinnedAt`). Then "3 stations" over "**13** µg/m³ avg" (count only when no single
  parameter is selected), then a zoom-in `OutlinedIconButton` in the primary outlined button colours (`OutlinedActionButton`: white fill, 1.2 dp primary border and icon), the same 48 dp as the marker with its halo. No close ×:
  tapping the callout or the map closes it. Text and colours as the session map's reading tooltip.
  *Changed 2026-12-07: earlier versions floated at the bottom of the map, then sat beside the cluster.*
- The tap also **centres the map on the cluster** (the SDKs' default marker-tap behaviour, kept on
  purpose), so the callout, which can't flip sides without leaving its cluster, has room to the right.
- It's Compose drawn in `ExploreMap`'s `overlay` slot (same idea as `PlatformMap`), placed from the live
  camera, not a map info window: Android draws info windows as a bitmap, so a button inside one can't
  take its own tap. Placement uses centre + zoom only, so **rotation and tilt are off on the Explore
  map** (as on the session map).
- **Zoom in** flies to the cluster's centre, **3 levels** closer, capped at **17** (the map zoom from which
  the server stops clustering), and closes the callout. The server sends no member bounds to fit to.
- The callout closes on a tap on the map, and by itself once its cluster is no longer in the response
  (matched by location, so a refetch of the same cell keeps it open). `ExploreViewModel.selectCluster`
  / `dismissCluster` / `zoomIntoCluster`.
- Unit after the average = `MeasurementType.unitSymbol` (a cluster carries none; values as
  `/explore/map` sends them for stations: µg/m³, ppb, ppb, F, %).

**Sizes** (deviate from Figma on purpose — design review 2026-11-18: "shrink measurement markers and
enlarge cluster markers, cluster markers should be larger than measurement markers, both smaller than
the current measurement marker"): the station marker shrinks by matching Figma's pill (`783:5110`:
padding 12/10 × 6 dp, 4 dp gap, Label Small in `on-primary-container`, elevation 1) — it used to be
built bigger, with Label Medium. Station halo stays **56 dp**, centred on the pill's dot / AirBeam
glyph (Figma `783:5396`), not on the pill. Cluster grows to a **48 dp** halo + 24 dp dot. Figma still
shows 64 dp station halos and 32 dp clusters (`795:2706`).

Matches the API: the server sends `value` only when exactly one `measurement_type` is selected
(`API_V3.md` → *Explore map*), and colour comes from the user's local thresholds
(`DOMAIN_KNOWLEDGE.md` → *Explore map*).

## Filters bottom sheet

Header: `Cancel` · **Filters** · `Done`. Footer: `Clear all` · `Show N results` (outlined button).

- **SOURCE** — single choice: `Show all` (default) · `Only AirBeam Fixed` · `Only Government`.
  → `sources` = omitted / `airbeam` / `government`.
- **PARAMETER** — `Show all` (default) · `Particulate matter` · `Nitrogen Dioxide (NO₂)` · `Ozone` ·
  `Temperature` · `Humidity`. **Multi-select** (confirmed by product 2026-10-23); `Show all` = none
  selected. → `measurement_types` = omitted / comma-joined list.
- Selection is edited in the sheet and applied on `Done` / `Show N results`; `Cancel` discards it.

## Open points

- **`Show N results`** needs a count for the *pending* (not yet applied) filters — fetch with them;
  N = stations + Σ cluster `count` in the viewport. Not built yet.
- **Search by name** — done — Places SDK on both platforms via PlaceSearch; moves the camera to zoom 10 like legacy SearchLocationResultFragment.
- **Units** in the value pill: PM `µg/m³`, NO₂/Ozone `ppb`, Temperature °F (°C = display-time
  conversion), Humidity `%`.
