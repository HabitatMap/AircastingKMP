package pl.llp.aircasting.data.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import pl.llp.aircasting.domain.DataSource

/** One direction of an alert: email past [thresholdValue], at most once per [frequency] hours (1 or 24). */
@Serializable
data class AlertSettingDto(
  @SerialName("threshold_value") val thresholdValue: Double,
  val frequency: Int,
)

/**
 * The caller's alerts on one stream. Null = no alert that way; with `explicitNulls = false` a null is left
 * out of the PUT body, which the server reads the same as null.
 */
@Serializable
data class StreamAlertsDto(
  @SerialName("sensor_name") val sensorName: String,
  val above: AlertSettingDto? = null,
  val below: AlertSettingDto? = null,
)

@Serializable
private data class ReplaceAlertsRequest(val alerts: List<StreamAlertsDto>)

/**
 * `/api/v3/fixed_sessions/{uuid}/threshold_alerts` for an AirBeam session, `/api/v3/stations/{uuid}/…` for a
 * government station; same API, bearer auth. Alerts have no ids: a stream is addressed by `sensor_name`, and
 * PUT is a **full replace** of the caller's alerts on the station — a stream or direction left out is deleted.
 * Only the caller's alerts are read or touched.
 */
class ThresholdAlertsApi(private val client: HttpClient) {
  suspend fun alerts(userToken: String, uuid: String, source: DataSource): List<StreamAlertsDto> =
    client.get(path(uuid, source)) { aircastingBearerAuth(userToken) }.body()

  /** Returns the alerts as now stored. */
  suspend fun replace(userToken: String, uuid: String, source: DataSource, alerts: List<StreamAlertsDto>): List<StreamAlertsDto> =
    client.put(path(uuid, source)) {
      aircastingBearerAuth(userToken)
      contentType(ContentType.Application.Json)
      setBody(ReplaceAlertsRequest(alerts))
    }.body()

  // Phone mic sessions are mobile and never get here; they'd live with the other sessions if they did.
  private fun path(uuid: String, source: DataSource) = when (source) {
    DataSource.AirBeam, DataSource.PhoneMic -> ApiEndpoints.v3FixedSessionThresholdAlerts(uuid)
    DataSource.Government -> ApiEndpoints.v3StationThresholdAlerts(uuid)
  }
}
