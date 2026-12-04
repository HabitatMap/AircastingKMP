package pl.llp.aircasting.data.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One alert as `GET /api/fixed/threshold_alerts` lists it. The backend emails the user when the stream
 * ([sessionUuid] + [sensorName]) goes above [thresholdValue], at most once per [frequency] **hours**
 * (`ThresholdAlertsWorker`: `last_email_at + frequency.hours`; the spec's "minutes" is wrong).
 */
@Serializable
data class ThresholdAlertDto(
  val id: Long,
  @SerialName("session_uuid") val sessionUuid: String,
  @SerialName("sensor_name") val sensorName: String,
  @SerialName("threshold_value") val thresholdValue: Double,
  val frequency: Int,
  /** Seconds from UTC. */
  @SerialName("timezone_offset") val timezoneOffset: Int,
)

/** The create body's `data`: same fields, no id yet. */
@Serializable
data class NewThresholdAlertDto(
  @SerialName("session_uuid") val sessionUuid: String,
  @SerialName("sensor_name") val sensorName: String,
  @SerialName("threshold_value") val thresholdValue: Double,
  val frequency: Int,
  @SerialName("timezone_offset") val timezoneOffset: Int,
)

@Serializable
private data class CreateThresholdAlertRequest(val data: NewThresholdAlertDto)

@Serializable
private data class CreatedThresholdAlert(val id: Long)

/**
 * Pre-v3 endpoints, **Basic auth only**: `Api::Fixed::ThresholdAlertsController` runs
 * `authenticate_user_from_token!`, which reads `Basic <token>:X` and ignores Bearer.
 * There is no update: an edit is delete + create (one alert per user and stream).
 */
class ThresholdAlertsApi(private val client: HttpClient) {
  suspend fun alerts(userToken: String): List<ThresholdAlertDto> =
    client.get(ApiEndpoints.ThresholdAlerts) { aircastingTokenBasicAuth(userToken) }.body()

  /** Returns the new alert's id. */
  suspend fun createAlert(userToken: String, alert: NewThresholdAlertDto): Long =
    client.post(ApiEndpoints.ThresholdAlerts) {
      aircastingTokenBasicAuth(userToken)
      contentType(ContentType.Application.Json)
      setBody(CreateThresholdAlertRequest(alert))
    }
      .body<CreatedThresholdAlert>()
      .id

  suspend fun deleteAlert(userToken: String, alertId: Long) {
    client.delete(ApiEndpoints.thresholdAlert(alertId)) { aircastingTokenBasicAuth(userToken) }
  }
}
