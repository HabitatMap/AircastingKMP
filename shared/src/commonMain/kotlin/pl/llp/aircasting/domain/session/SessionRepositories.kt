package pl.llp.aircasting.domain.session

import kotlinx.coroutines.flow.Flow
import pl.llp.aircasting.domain.GeoLocation
import kotlin.time.Instant

interface SessionRepository {
  suspend fun insert(session: Session)
  suspend fun find(uuid: String): Session?
  suspend fun markFinishedOnServer(uuid: String)
  suspend fun setShareUrl(uuid: String, shareUrl: String)
  /** Name and tags, as the user edited them. */
  suspend fun updateDetails(uuid: String, name: String, tags: List<String>)
  fun observe(uuid: String): Flow<Session?>
  fun observeAll(): Flow<List<Session>>
  suspend fun updateStatus(uuid: String, status: SessionStatus)
  suspend fun finish(uuid: String, endTime: Instant)
  /** Removes the row for good, its streams, measurements, notes and outbox rows with it (cascade). */
  suspend fun delete(uuid: String)

  /** Uuids of mobile sessions stopped locally whose `end_time` the server doesn't have yet. */
  fun observeAwaitingFinish(): Flow<List<String>>

  /** Uuids of sessions deleted on the phone whose DELETE the server hasn't had yet. */
  fun observeDeleted(): Flow<List<String>>
}

interface MeasurementStreamRepository {
  suspend fun findOrCreate(
    sessionUuid: String,
    sensorName: String,
    unitSymbol: String,
    sensorTypeId: Int? = null,
  ): Long

  suspend fun findBySession(sessionUuid: String): List<MeasurementStream>
  fun observeBySession(sessionUuid: String): Flow<List<MeasurementStream>>
  suspend fun setSensorTypeId(streamId: Long, sensorTypeId: Int)
}

interface MeasurementRepository {
  /**
   * Data that originated elsewhere — downloaded, followed, explored, fixed. Stored only;
   * never becomes upload work.
   * @return how many rows were newly stored; the rest already existed for (stream, time).
   */
  suspend fun insertAll(measurements: List<Measurement>): Int
  /**
   * Data recorded on this phone. Stores AND enqueues for upload, in one transaction.
   * Only newly stored rows are enqueued — an OR IGNORE-skipped duplicate was enqueued
   * when it was first recorded.
   * @return how many rows were newly stored.
   */
  suspend fun insertRecorded(measurements: List<Measurement>): Int
  /** Newest-first window. Replaces the old `active_sessions_measurements` table. */
  fun observeRecent(streamId: Long, limit: Int): Flow<List<Measurement>>
  suspend fun lastTime(streamId: Long): Instant?
  /** Location of the session's newest located reading, any stream. */
  suspend fun lastLocation(sessionUuid: String): GeoLocation?
}