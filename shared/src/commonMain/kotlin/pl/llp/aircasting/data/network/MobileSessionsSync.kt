package pl.llp.aircasting.data.network

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.local.db.AppDatabase
import kotlin.time.Instant

/**
 * Mirrors the user's finished mobile sessions from the backend into the DB, for Past (docs/SYNC.md §3):
 * recorded on another phone, in the legacy app, or on this phone before a reinstall. Metadata only; the
 * readings download when the session's details open.
 */
class MobileSessionsSync(
  private val api: MobileSessionsApi,
  private val auth: AuthSession,
  private val db: AppDatabase,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  /**
   * The whole list, page by page. Stores a session only once the server has it finished, and never over
   * a row this phone is still uploading. After a complete walk, a stored session the server owns but the
   * walk never saw is deleted once its own GET answers 404. Returns whether the walk completed.
   */
  suspend fun syncAll(): Boolean = auth.attempt(log, "mobile_sessions walk") { token ->
    val seen = walkList(
      fetchPage = { page -> api.listSessions(token, page).let { it.meta to it.sessions } },
      uuidOf = MobileSessionSummaryDto::uuid,
      store = { sessions -> write { sessions.forEach { store(it) } } },
    ) ?: return@attempt false
    val unseen = withContext(ioDispatcher) { db.mobileSessionQueries.selectOnServerUuids().executeAsList() } - seen
    val gone = confirmedGone(unseen) { api.getSession(token, it) }
    write { gone.forEach { sessionQueries.deleteSession(it) } }
    true
  }

  /**
   * A downloaded session's readings, on details open: each stream with none stored and never fetched gets
   * `[start_time, end_time]` in 12 h windows, with locations, then `synced_until`. Once only: a finished
   * session never changes. A session recorded here already has its readings, and one still uploading
   * (not the server's yet) is skipped. A failed download leaves nothing marked, so the next open retries.
   */
  suspend fun syncMeasurements(uuid: String): Boolean = auth.attempt(log, "$uuid: measurements") { token ->
    val (session, streams) = withContext(ioDispatcher) {
      val session = db.sessionQueries.selectSessionByUuid(uuid).executeAsOneOrNull()
      val streams = db.measurementStreamQueries.selectStreamsBySession(uuid).executeAsList().filter {
        it.synced_until == null && db.measurementQueries.selectLastTimeByStream(it.id).executeAsOneOrNull() == null
      }
      session to streams
    }
    val end = session?.end_time
    if (session == null || end == null || !session.is_finished_on_server || session.deleted) return@attempt true
    streams.forEach { stream ->
      val readings = fetchIn12hWindows(session.start_time, end) { from, to ->
        api.measurements(token, uuid, stream.sensor_name, from, to)
      }
      write {
        readings.forEach {
          measurementQueries.insertMeasurement(stream.id, Instant.fromEpochMilliseconds(it.time), it.value, it.latitude, it.longitude)
        }
        measurementStreamQueries.updateSyncedUntil(end, stream.id)
        // A no-op write to the sessions row: Past listens to that table only, so its card picks up the new aggregates.
        sessionQueries.markFinishedOnServer(uuid)
      }
    }
    true
  }

  /**
   * A server-owned session's notes, on every details open: notes can still change on the web, unlike
   * readings. Matched by server id: new ones are stored (with their photo), edited ones updated, ones
   * gone from the list removed. This phone's own unsent changes win, and a note being created right now
   * (no server id yet) skips the whole session: its server copy would land here as a duplicate.
   */
  suspend fun syncNotes(uuid: String): Boolean = auth.attempt(log, "$uuid: notes") { token ->
    val (session, knownBefore) = withContext(ioDispatcher) {
      db.sessionQueries.selectSessionByUuid(uuid).executeAsOneOrNull() to
        db.noteQueries.selectWithRemoteId(uuid).executeAsList().mapNotNull { it.remote_id }.toSet()
    }
    if (session == null || !session.is_finished_on_server || session.deleted) return@attempt true
    val zone = TimeZone.of(session.time_zone)
    val notes = api.listNotes(token, uuid)
    val photos = notes.filter { it.id !in knownBefore }.mapNotNull { note ->
      note.photoLocation?.let { note.id to api.notePhoto(it) }
    }.toMap()
    write {
      if (noteQueries.selectPending(uuid).executeAsList().isNotEmpty()) return@write
      val local = noteQueries.selectWithRemoteId(uuid).executeAsList().associateBy { it.remote_id }
      notes.forEach { note ->
        val time = note.wallClockIn(zone) ?: return@forEach
        val row = local[note.id]
        if (row == null) {
          noteQueries.insertDownloaded(uuid, time, note.text, note.latitude, note.longitude, photos[note.id], note.id)
        } else {
          noteQueries.updateDownloaded(note.text, time, note.latitude, note.longitude, row.id)
        }
      }
      // Only notes known before the list was fetched: one uploaded meanwhile isn't in that list yet.
      val onServer = notes.map { it.id }.toSet()
      local.values
        .filter { it.remote_id in knownBefore && it.remote_id !in onServer && !it.edited && !it.deleted }
        .forEach { noteQueries.purge(it.id) }
    }
    true
  }

  /**
   * Never returns: whenever no one is signed in (also at launch), deletes the mobile sessions the server
   * has, so the next account never sees them. One still uploading stays: nothing recorded is lost.
   */
  suspend fun clearWhenSignedOut() {
    auth.state.map { it.tokenOrNull == null }.distinctUntilChanged().filter { it }.collect {
      write { mobileSessionQueries.deleteAllOnServer() }
    }
  }

  private fun AppDatabase.store(dto: MobileSessionSummaryDto) {
    // Still recording or uploading somewhere: that phone's copy is ahead of this one. A later walk sees it finished.
    val finishedAt = dto.finishedAt ?: return
    val start = dto.startTime?.let(Instant::fromEpochMilliseconds) ?: run {
      log.w { "${dto.uuid}: no start_time; not stored" }
      return
    }
    val end = Instant.fromEpochMilliseconds(dto.endTime ?: finishedAt)
    val tags = dto.tagList.orEmpty().split(',', ' ').filter { it.isNotBlank() }
    mobileSessionQueries.insertDownloadedIfAbsent(
      dto.uuid, dto.title, tags, dto.device?.macAddress, dto.device?.model, start, end, dto.latitude,
      dto.longitude, dto.isContributingToCrowdMap, dto.timeZone, dto.shareUrl,
    )
    mobileSessionQueries.updateDownloaded(dto.title, tags, dto.isContributingToCrowdMap, dto.shareUrl, dto.uuid)
    // This phone's own row, not uploaded yet: its streams are its own too.
    val row = sessionQueries.selectSessionByUuid(dto.uuid).executeAsOne()
    if (!row.is_finished_on_server || row.deleted) return
    dto.streams.forEach { (sensorName, stream) ->
      measurementStreamQueries.insertStreamIfAbsent(dto.uuid, sensorName, stream.unitSymbol, stream.sensorTypeId?.toLong())
      measurementStreamQueries.setServerAverage(stream.averageValue, dto.uuid, sensorName)
    }
  }

  /** `date` is the recording phone's wall clock in the session's zone; a trailing `.000Z` is ignored. */
  private fun NoteDto.wallClockIn(zone: TimeZone): Instant? =
    runCatching { LocalDateTime.parse(date.take(19)).toInstant(zone) }
      .onFailure { log.w { "note $id: unreadable date $date; not stored" } }
      .getOrNull()

  private suspend fun write(block: AppDatabase.() -> Unit) =
    withContext(ioDispatcher) { db.transaction { db.block() } }

  private companion object {
    val log = Logger.withTag("MobileSessionsSync")
  }
}
