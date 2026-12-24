package pl.llp.aircasting.data.local

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import pl.llp.aircasting.data.local.db.FixedUploadQueueQueries
import pl.llp.aircasting.domain.session.FixedReading
import pl.llp.aircasting.domain.session.FixedUploadQueue

class LocalFixedUploadQueue(
  private val queries: FixedUploadQueueQueries,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FixedUploadQueue {

  override suspend fun enqueue(readings: List<FixedReading>): Unit = withContext(ioDispatcher) {
    queries.transaction {
      readings.forEach { queries.enqueue(it.sessionUuid, it.sensorName, it.time, it.value) }
    }
  }

  override suspend fun sessions(): List<String> = withContext(ioDispatcher) {
    queries.selectSessions().executeAsList()
  }

  override suspend fun pending(sessionUuid: String, sensorNames: Collection<String>, limit: Int): List<FixedReading> =
    withContext(ioDispatcher) {
      queries.selectPending(sessionUuid, sensorNames, limit.toLong()) { uuid, sensorName, time, value ->
        FixedReading(uuid, sensorName, time, value)
      }.executeAsList()
    }

  override suspend fun acknowledge(readings: List<FixedReading>): Unit = withContext(ioDispatcher) {
    queries.transaction {
      readings.forEach { queries.acknowledge(it.sessionUuid, it.sensorName, it.time) }
    }
  }

  override suspend fun count(sessionUuid: String): Long = withContext(ioDispatcher) {
    queries.countBySession(sessionUuid).executeAsOne()
  }

  override suspend fun countAll(): Long = withContext(ioDispatcher) {
    queries.countAll().executeAsOne()
  }

  override suspend fun drop(sessionUuid: String): Unit = withContext(ioDispatcher) {
    queries.deleteBySession(sessionUuid)
  }
}
