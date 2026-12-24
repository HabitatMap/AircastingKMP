package pl.llp.aircasting.data.network.upload

import co.touchlab.kermit.Logger
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.network.MobileSessionsApi
import pl.llp.aircasting.domain.session.Measurement
import pl.llp.aircasting.domain.session.MeasurementStreamRepository
import pl.llp.aircasting.domain.session.UploadOutbox

/** Drains one mobile session's outbox to `POST /api/v3/mobile_sessions/{uuid}/measurements`. */
class MobileMeasurementUploader(
  private val api: MobileSessionsApi,
  private val outbox: UploadOutbox,
  private val streams: MeasurementStreamRepository,
  private val auth: AuthSession,
) {
  private val log = Logger.withTag("Upload")

  /** Sessions whose unsendable rows are already logged since launch. */
  private val loggedUntyped = mutableSetOf<String>()
  private val loggedUnlocated = mutableSetOf<String>()

  /**
   * Sends what is pending now, in batches of at most [MobileMeasurementPayload.MaxFrames].
   * Throws if a request fails — rows are acknowledged only after a successful response, so
   * anything unsent stays queued for the next call.
   */
  suspend fun upload(sessionUuid: String) {
    val token = auth.state.value.tokenOrNull ?: return
    val sensorTypeIds = streams.findBySession(sessionUuid)
      .mapNotNull { stream -> stream.sensorTypeId?.let { stream.id to it } }
      .toMap()

    var sent = 0
    do {
      val pending = outbox.pending(sessionUuid, MobileMeasurementPayload.MaxFrames)
      val sendable = pending.mapNotNull { measurement ->
        val sensorTypeId = sensorTypeIds[measurement.streamId] ?: return@mapNotNull null
        val location = measurement.location ?: return@mapNotNull null
        measurement to MobileFrame(measurement.time, sensorTypeId, measurement.value, location)
      }
      if (sendable.size < pending.size) {
        logUnsendable(sessionUuid, pending, sensorTypeIds.keys)
      }
      if (sendable.isEmpty()) break

      api.uploadMeasurementsBinary(token, sessionUuid, MobileMeasurementPayload.encode(sendable.map { it.second }))
      outbox.acknowledge(sendable.map { it.first })
      sent += sendable.size
    } while (pending.size == MobileMeasurementPayload.MaxFrames)
    if (sent > 0) log.d { "$sessionUuid: $sent measurements uploaded" }
  }

  /**
   * Once per session, not on every pass: the loop comes back every minute while recording, and each Error
   * uploads the log files to Sentry. A phone without a location is expected, so that is a warning.
   */
  private fun logUnsendable(sessionUuid: String, pending: List<Measurement>, typedStreams: Set<Long>) {
    val (typed, untyped) = pending.partition { it.streamId in typedStreams }
    val unlocated = typed.count { it.location == null }
    if (untyped.isNotEmpty() && loggedUntyped.add(sessionUuid)) {
      log.e { "$sessionUuid: ${untyped.size} rows of streams without sensor_type_id stay queued" }
    }
    if (unlocated > 0 && loggedUnlocated.add(sessionUuid)) {
      log.w { "$sessionUuid: $unlocated rows without a location stay queued" }
    }
  }
}
