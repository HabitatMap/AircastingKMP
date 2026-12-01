package pl.llp.aircasting.data.network

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.local.db.AppDatabase
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * Mirrors the user's own fixed sessions from the backend into the DB; the screens observe the DB.
 * The backend is the only source of truth: nothing here is ever sent back. Signed out → no request.
 * Failures are logged only: the stored rows stay on screen until a later sync succeeds.
 */
class FixedSessionsSync(
  private val api: FixedSessionsApi,
  private val auth: AuthSession,
  private val db: AppDatabase,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  /**
   * `GET /fixed_sessions`: stores each session; one the backend reports finished (e.g. on the web) is
   * stored as finished, so its card leaves Active and it shows in Past Sessions through the DB flow.
   */
  suspend fun syncList() = withToken("fixed_sessions sync") { token ->
    // One page of the server's maximum (500), newest first. Pending `status=active` (docs/SYNC.md §5.2).
    val sessions = api.listSessions(token).sessions
    write { sessions.forEach { sync(it) } }
  }

  /**
   * The whole list, page by page (docs/SYNC.md §3), each page stored as [syncList] stores one. After a
   * complete walk, a stored session the walk never saw is deleted once its own GET answers 404. Rows
   * deleted on the phone are left to the upload loop. Returns whether the walk completed.
   */
  suspend fun syncAll(): Boolean = auth.attempt(log, "fixed_sessions walk") { token ->
    val seen = walkList(
      fetchPage = { page -> api.listSessions(token, page).let { it.meta to it.sessions } },
      uuidOf = FixedSessionDto::uuid,
      store = { sessions -> write { sessions.forEach { sync(it) } } },
    ) ?: return@attempt false
    val unseen = withContext(ioDispatcher) { db.fixedSessionQueries.selectStoredFixedUuids().executeAsList() } - seen
    val gone = confirmedGone(unseen) { api.getSession(token, it) }
    write { gone.forEach { sessionQueries.deleteSession(it) } }
    true
  }

  /** `GET /fixed_sessions/{uuid}`: refreshes one session (details opened); finished there → finished here. */
  suspend fun syncSession(uuid: String) = withToken("$uuid: sync") { token ->
    val session = api.getSession(token, uuid)
    write { sync(session) }
  }

  /**
   * One stream's history for the details graph: the 24 h before its newest stored reading (written by
   * [syncList]/[syncSession]), fetching only what came after the previous graph sync, then dropping
   * older readings. Legacy `DownloadMeasurementsService` + `LastMeasurementSyncCalculator` (since the
   * last sync, capped at 24 h) + `RemoveOldMeasurementsService` (keep 24 h). Uses its own cursor
   * (`synced_until`), not the newest reading: list syncs store the newest reading alone, past a gap.
   */
  suspend fun syncMeasurements(uuid: String, sensorName: String) = withToken("$uuid $sensorName: measurements") { token ->
    val (stream, newest) = withContext(ioDispatcher) {
      val stream = db.measurementStreamQueries.selectStream(uuid, sensorName).executeAsOneOrNull()
      stream to stream?.let { db.measurementQueries.selectLastTimeByStream(it.id).executeAsOneOrNull() }
    }
    if (stream == null || newest == null) return@withToken // never reported: nothing to anchor the 24 h on
    val from = newest - HISTORY
    val start = stream.synced_until?.let { it + 1.milliseconds }?.takeIf { it > from } ?: from
    val readings = if (start > newest) emptyList() else {
      fetchIn12hWindows(start, newest) { from, to -> api.measurements(token, uuid, sensorName, from, to) }
    }
    write {
      readings.forEach {
        measurementQueries.insertMeasurement(stream.id, Instant.fromEpochMilliseconds(it.time), it.value, null, null)
      }
      measurementStreamQueries.updateSyncedUntil(newest, stream.id)
      measurementQueries.deleteOlderThan(stream.id, from)
    }
  }

  /**
   * The user's Finish button: decommissions the session on the server. The answer's finished_at is the
   * only thing that finishes the row here (the backend is the source of truth for it).
   */
  suspend fun finish(uuid: String) = withToken("$uuid: finish") { token ->
    val finishedAt = api.finishSession(token, uuid).finishedAt ?: return@withToken
    write { fixedSessionQueries.finishFixed(Instant.fromEpochMilliseconds(finishedAt), uuid) }
  }

  /**
   * Never returns: deletes every stored fixed session whenever no one is signed in (also at launch), so
   * the next account never sees the previous one's. Legacy `LogoutService` clears the whole DB on logout;
   * mobile sessions are left alone here.
   */
  suspend fun clearWhenSignedOut() {
    auth.state.map { it.tokenOrNull == null }.distinctUntilChanged().filter { it }.collect {
      write { fixedSessionQueries.deleteAllFixed() }
    }
  }

  private suspend fun withToken(what: String, block: suspend (token: String) -> Unit) {
    auth.attempt(log, what) { token -> block(token).let { true } }
  }

  private suspend fun write(block: AppDatabase.() -> Unit) =
    withContext(ioDispatcher) { db.transaction { db.block() } }

  /**
   * The session row, its streams and each stream's newest reading, if any (what the Active card shows;
   * none yet → "No data yet"). The backend sets start_time at creation; the spec still marks it nullable,
   * so an entry without one is skipped rather than stored.
   */
  /**
   * Stores the session either way; one the backend reports finished goes straight to Past Sessions.
   * The backend's finished_at is the only thing that finishes a row (here or from [finish]). A null
   * finished_at never reopens a row: [store] doesn't touch status/end_time.
   */
  private fun AppDatabase.sync(dto: FixedSessionDto) {
    store(dto)
    val finishedAt = dto.finishedAt ?: return
    fixedSessionQueries.finishFixed(Instant.fromEpochMilliseconds(finishedAt), dto.uuid)
  }

  private fun AppDatabase.store(dto: FixedSessionDto) {
    val start = dto.startTime?.let(Instant::fromEpochMilliseconds) ?: run {
      log.w { "${dto.uuid}: no start_time; not stored" }
      return
    }
    val tags = dto.tagList.split(',', ' ').filter { it.isNotBlank() }
    // Indoor sessions carry the 200, 200 placeholder: no place to store.
    val latitude = dto.latitude.takeUnless { dto.isIndoor }
    val longitude = dto.longitude.takeUnless { dto.isIndoor }
    val reported = dto.lastMeasurementAt?.let(Instant::fromEpochMilliseconds)
    fixedSessionQueries.insertFixedIfAbsent(
      dto.uuid, dto.title, tags, dto.device?.model, start, latitude, longitude, dto.isIndoor, dto.timeZone,
      reported,
    )
    fixedSessionQueries.updateFixed(
      dto.title, tags, dto.device?.model, start, latitude, longitude, dto.isIndoor, dto.timeZone, reported,
      dto.shareUrl, dto.uuid,
    )
    dto.streams.values.forEach { stream ->
      measurementStreamQueries.insertStreamIfAbsent(dto.uuid, stream.sensorName, stream.unitSymbol, null)
      val last = stream.lastMeasurement ?: return@forEach
      val streamId = measurementStreamQueries.selectStream(dto.uuid, stream.sensorName).executeAsOne().id
      measurementQueries.insertMeasurement(streamId, Instant.fromEpochMilliseconds(last.time), last.value, null, null)
    }
  }

  private companion object {
    val HISTORY = 24.hours
    val log = Logger.withTag("FixedSessionsSync")
  }
}
