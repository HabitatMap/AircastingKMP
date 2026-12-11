package pl.llp.aircasting.battery

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.i18n.Strings

/** Puts a [BatteryNotice] in front of the user. Android: an ongoing notification; iOS: a banner replacing the last one. */
interface BatteryNotifier {
  fun show(notice: BatteryNotice, strings: Strings)

  /** Takes the battery notification away, if one is up. */
  fun clear()
}

/** The notification text: legacy `battery_level_low` at 15 % or less, else the bare percent. */
fun BatteryNotice.text(strings: Strings): String =
  if (isLow) strings.batteryLow(percent) else strings.batteryLevel(percent)

/**
 * When the battery notification is up — legacy `NewSessionController` starting and
 * `BatteryLevelService` stopping itself:
 * - only while a mobile session records on an AirBeam Mini (the only AirBeam legacy did it for);
 * - gone when the session stops, and while the link reconnects;
 * - after a reconnect, the [BatteryNoticePolicy] starts afresh, as legacy's restarted service did.
 *
 * Not tied to the app's push-notifications setting: legacy didn't either.
 */
class BatteryMonitor(
  /** [pl.llp.aircasting.recording.RecordingEngine.recording]: a mobile session records over the link. */
  private val recording: Flow<Boolean>,
  private val link: AirBeamLink,
  private val notifier: BatteryNotifier,
  /** The copy in the app's language at the time a notice is shown. */
  private val strings: () -> Strings,
) {
  /** Never returns; launched once for the life of the process. */
  @OptIn(ExperimentalCoroutinesApi::class)
  suspend fun run() {
    combine(recording, link.state) { recording, state -> if (recording) watched(state) else null }
      .distinctUntilChanged()
      .collectLatest { mini ->
        notifier.clear()
        if (mini == null) return@collectLatest
        val policy = BatteryNoticePolicy()
        link.battery.collect { percent -> policy.next(percent)?.let { notifier.show(it, strings()) } }
      }
  }

  /** The Mini whose battery to show: connected, so not while connecting or reconnecting. */
  private fun watched(state: LinkState): DiscoveredAirBeam? =
    (state as? LinkState.Connected)?.target?.takeIf { it.device is AirBeamDevice.Mini }
}
