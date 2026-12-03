package pl.llp.aircasting.alerts

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.data.network.NewThresholdAlertDto
import pl.llp.aircasting.data.network.ThresholdAlertsApi

/**
 * A session's threshold alerts, on the server. Online only and not stored locally, like legacy
 * (`ThresholdAlertRepository`): the server sends the emails, and the sheet reads them fresh each time.
 */
interface ThresholdAlerts {
  /** Null = couldn't load: signed out, offline or a server error. */
  suspend fun forSession(uuid: String): List<ThresholdAlert>?

  /** Sends [changes] in order. False if any failed; the rest are still sent, like legacy `saveEditedAlerts`. */
  suspend fun apply(uuid: String, changes: List<AlertChange>): Boolean
}

/**
 * [timezoneOffsetSeconds]: the phone's offset from UTC now, as legacy `TimezoneHelper` sends it. The server
 * stores it with the alert; its worker compares UTC times, so it only matters for the email's wording.
 */
class RemoteThresholdAlerts(
  private val api: ThresholdAlertsApi,
  private val auth: AuthSession,
  private val timezoneOffsetSeconds: () -> Int,
) : ThresholdAlerts {

  override suspend fun forSession(uuid: String): List<ThresholdAlert>? {
    val token = auth.state.value.tokenOrNull ?: return null
    return attempt("$uuid: alerts load") {
      // The server only lists all of the user's alerts.
      api.alerts(token)
        .filter { it.sessionUuid == uuid }
        .map { ThresholdAlert(it.id, it.sensorName, it.thresholdValue, AlertFrequency.fromHours(it.frequency)) }
    }
  }

  override suspend fun apply(uuid: String, changes: List<AlertChange>): Boolean {
    val token = auth.state.value.tokenOrNull ?: return false
    // Not all { }: that stops at the first failure, and an unrelated stream's change should still go.
    return changes.map { change ->
      attempt("$uuid: $change") {
        when (change) {
          is AlertChange.Delete -> api.deleteAlert(token, change.id)
          is AlertChange.Create -> api.createAlert(
            token,
            NewThresholdAlertDto(
              sessionUuid = uuid,
              sensorName = change.sensorName,
              thresholdValue = change.setting.threshold,
              frequency = change.setting.frequency.hours,
              timezoneOffset = timezoneOffsetSeconds(),
            ),
          )
        }
      } != null
    }.all { it }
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
