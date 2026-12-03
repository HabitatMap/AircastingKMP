package pl.llp.aircasting.alerts

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_notification_add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.koinInject
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.AuthState
import pl.llp.aircasting.domain.DataSource
import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.i18n.LocalStrings

/**
 * Whether the server can alert on this station. It looks the stream up in its `sessions` table
 * (`StreamsRepository#find_by_session_uuid_and_sensor_name`), so gov stations are out; a finished session
 * gets no new readings; mobile is out as in legacy.
 */
val StationDetails.acceptsAlerts: Boolean
  get() = source == DataSource.AirBeam && type == SessionType.FIXED && endTime == null

val StationDetails.alertStreams: List<AlertStream> get() = streams.map { AlertStream(it.sensorName, it.unitSymbol) }

/**
 * The details app bar's bell (Figma `notification_add`, 859:6162) on a station that [acceptsAlerts], for a
 * signed-in user (alerts belong to an account); [onClick] opens the alerts screen. Always the "add" bell —
 * the "active" one needs the alerts fetched on every open; not built yet.
 */
@Composable
fun ThresholdAlertsAction(details: StationDetails?, onClick: () -> Unit) {
  val auth by koinInject<AuthSession>().state.collectAsStateWithLifecycle()
  if (details == null || !details.acceptsAlerts || auth !is AuthState.SignedIn) return
  IconButton(onClick = onClick) {
    Icon(painterResource(Res.drawable.ic_notification_add), contentDescription = LocalStrings.current.sessionSetNotification)
  }
}
