package pl.llp.aircasting.data.network.upload

import co.touchlab.kermit.Logger
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.network.FixedSessionsApi
import pl.llp.aircasting.domain.session.FixedUploadQueue

enum class FixedUploadResult {
  /** Nothing left queued for the session. */
  Uploaded,
  /** Some streams have no `sensor_type_id` on the server; their readings stay queued. */
  Unsendable,
  /** `404`: not this account's session (or deleted). Its readings were dropped. */
  NotOnServer,
  SignedOut,
}

/** Drains [FixedUploadQueue] to `POST /api/v3/fixed_sessions/{uuid}/measurements` (decision 1). */
class FixedStorageUploader(
  private val api: FixedSessionsApi,
  private val queue: FixedUploadQueue,
  private val auth: AuthSession,
) {
  private val log = Logger.withTag("FixedUpload")

  /**
   * One result per queued session. Throws if a request fails other than with `404` on the session
   * lookup: what was not acknowledged stays queued for the next call.
   */
  suspend fun uploadAll(): Map<String, FixedUploadResult> = queue.sessions().associateWith { upload(it) }

  private suspend fun upload(uuid: String): FixedUploadResult {
    val token = auth.state.value.tokenOrNull ?: return FixedUploadResult.SignedOut
    val sensorTypeIds = try {
      api.getSession(token, uuid).streams.values
        .mapNotNull { stream -> stream.sensorTypeId?.let { stream.sensorName to it } }
        .toMap()
    } catch (e: ClientRequestException) {
      if (e.response.status != HttpStatusCode.NotFound) throw e
      log.w { "$uuid: not on the server for this account; ${queue.count(uuid)} readings dropped" }
      queue.drop(uuid)
      return FixedUploadResult.NotOnServer
    }

    do {
      val batch = queue.pending(uuid, sensorTypeIds.keys, FixedMeasurementPayload.MaxFrames)
      if (batch.isEmpty()) break
      val frames = batch.map { FixedFrame(it.time, sensorTypeIds.getValue(it.sensorName), it.value) }
      api.uploadMeasurementsBinary(token, uuid, FixedMeasurementPayload.encode(frames))
      queue.acknowledge(batch)
    } while (batch.size == FixedMeasurementPayload.MaxFrames)

    val left = queue.count(uuid)
    if (left == 0L) return FixedUploadResult.Uploaded
    log.e { "$uuid: $left readings of streams without sensor_type_id stay queued" }
    return FixedUploadResult.Unsendable
  }
}
