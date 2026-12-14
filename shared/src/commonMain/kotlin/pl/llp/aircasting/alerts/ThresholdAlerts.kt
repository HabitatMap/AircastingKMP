package pl.llp.aircasting.alerts

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.network.AlertSettingDto
import pl.llp.aircasting.data.network.StreamAlertsDto
import pl.llp.aircasting.data.network.ThresholdAlertsApi
import pl.llp.aircasting.domain.DataSource

/**
 * A station's threshold alerts, on the server: one of the AirBeam fixed sessions, or a government station
 * ([DataSource] picks the endpoint). Online only and not stored locally, like legacy
 * (`ThresholdAlertRepository`): the server sends the emails, and the screen reads them fresh each time.
 */
interface ThresholdAlerts {
  /** Null = couldn't load: signed out, offline or a server error. */
  suspend fun forStation(uuid: String, source: DataSource): List<StreamAlerts>?

  /**
   * Makes [alerts] the user's complete set on [uuid]: any stream or direction left out is deleted. One
   * request, all or nothing. Returns what the server now stores, or null if it failed.
   */
  suspend fun replace(uuid: String, source: DataSource, alerts: List<StreamAlerts>): List<StreamAlerts>?
}

class RemoteThresholdAlerts(
  private val api: ThresholdAlertsApi,
  private val auth: AuthSession,
) : ThresholdAlerts {

  override suspend fun forStation(uuid: String, source: DataSource): List<StreamAlerts>? {
    val token = auth.state.value.tokenOrNull ?: return null
    return attempt("$uuid: alerts load") { api.alerts(token, uuid, source).map { it.toDomain() } }
  }

  override suspend fun replace(uuid: String, source: DataSource, alerts: List<StreamAlerts>): List<StreamAlerts>? {
    val token = auth.state.value.tokenOrNull ?: return null
    return attempt("$uuid: alerts save") {
      api.replace(token, uuid, source, alerts.map { it.toDto() }).map { it.toDomain() }
    }
  }

  /** [block]'s result, or null after logging any failure but cancellation. */
  private suspend fun <T : Any> attempt(what: String, block: suspend () -> T): T? = try {
    block()
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    log.w(e) { "$what failed" }
    null
  }

  private companion object {
    val log = Logger.withTag("ThresholdAlerts")
  }
}

private fun StreamAlertsDto.toDomain() = StreamAlerts(sensorName, above?.toDomain(), below?.toDomain())

private fun AlertSettingDto.toDomain() = AlertSetting(thresholdValue, AlertFrequency.fromHours(frequency))

private fun StreamAlerts.toDto() = StreamAlertsDto(sensorName, above?.toDto(), below?.toDto())

private fun AlertSetting.toDto() = AlertSettingDto(threshold, frequency.hours)
