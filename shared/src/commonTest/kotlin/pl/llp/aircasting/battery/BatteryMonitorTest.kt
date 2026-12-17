package pl.llp.aircasting.battery

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.FakeAirBeamLink
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.i18n.EnStrings
import pl.llp.aircasting.i18n.Strings
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Legacy `NewSessionController` + `BatteryLevelService`: battery notifications only while a mobile
 * session records on an AirBeam Mini; gone when it stops or the link drops; started afresh on reconnect.
 */
class BatteryMonitorTest {

  private val mini = DiscoveredAirBeam(DeviceId("mini"), "AirBeamMini-1", AirBeamDevice.Mini.V2)
  private val ab3 = DiscoveredAirBeam(DeviceId("ab3"), "AirBeam3-1", AirBeamDevice.AirBeam3)
  private val link = FakeAirBeamLink()
  private val recording = MutableStateFlow(false)
  private val notifier = FakeBatteryNotifier()

  private fun TestScope.monitor() {
    backgroundScope.launch { BatteryMonitor(recording, link, notifier) { EnStrings }.run() }
    runCurrent()
  }

  private fun TestScope.record(on: DiscoveredAirBeam) {
    link.state.value = LinkState.Connected(on)
    recording.value = true
    runCurrent()
  }

  private fun TestScope.battery(percent: Int) {
    link.battery.tryEmit(percent)
    runCurrent()
  }

  private fun announced() = notifier.events.filterIsInstance<Shown>().map { it.notice.announce }

  @Test
  fun `shows the battery while a session records on a mini`() = runTest {
    monitor()
    record(on = mini)

    battery(80)

    assertEquals(listOf(Shown(BatteryNotice(80, isLow = false, alert = false, announce = true))), notifier.events.filterIsInstance<Shown>())
  }

  @Test
  fun `announces only the first level of a session even after a reconnect`() = runTest {
    monitor()
    record(on = mini)
    battery(80)
    battery(70)

    link.state.value = LinkState.Reconnecting(mini, attempt = 1)
    runCurrent()
    link.state.value = LinkState.Connected(mini)
    runCurrent()
    battery(69)

    assertEquals(listOf(true, false, false), announced())
  }

  @Test
  fun `announces again in the next session`() = runTest {
    monitor()
    record(on = mini)
    battery(80)

    recording.value = false
    runCurrent()
    record(on = mini)
    battery(80)

    assertEquals(listOf(true, true), announced())
  }

  @Test
  fun `a low first level alerts and is not announced later`() = runTest {
    monitor()
    record(on = mini)
    battery(15)
    battery(11)

    assertEquals(listOf(true, false), notifier.events.filterIsInstance<Shown>().map { it.notice.alert })
    assertEquals(listOf(false, false), announced())
  }

  @Test
  fun `shows nothing for an airbeam3`() = runTest {
    monitor()
    record(on = ab3)

    battery(80)

    assertEquals(emptyList(), notifier.events.filterIsInstance<Shown>())
  }

  @Test
  fun `shows nothing while connected but not recording`() = runTest {
    monitor()
    link.state.value = LinkState.Connected(mini)
    runCurrent()

    battery(80)

    assertEquals(emptyList(), notifier.events.filterIsInstance<Shown>())
  }

  @Test
  fun `clears the notification when the session stops`() = runTest {
    monitor()
    record(on = mini)
    battery(80)

    recording.value = false
    link.state.value = LinkState.Idle
    runCurrent()

    assertEquals(Cleared, notifier.events.last())
  }

  @Test
  fun `clears the notification while reconnecting`() = runTest {
    monitor()
    record(on = mini)
    battery(80)

    link.state.value = LinkState.Reconnecting(mini, attempt = 1)
    runCurrent()

    assertEquals(Cleared, notifier.events.last())
  }

  @Test
  fun `a reconnect starts the rules afresh so a low battery alerts again`() = runTest {
    monitor()
    record(on = mini)
    battery(15)

    link.state.value = LinkState.Reconnecting(mini, attempt = 1)
    runCurrent()
    link.state.value = LinkState.Connected(mini)
    runCurrent()
    battery(15)

    assertEquals(
      listOf(Shown(BatteryNotice(15, isLow = true, alert = true)), Shown(BatteryNotice(15, isLow = true, alert = true))),
      notifier.events.filterIsInstance<Shown>(),
    )
  }
}

private sealed interface NotifierEvent
private data class Shown(val notice: BatteryNotice) : NotifierEvent
private data object Cleared : NotifierEvent

private class FakeBatteryNotifier : BatteryNotifier {
  val events = mutableListOf<NotifierEvent>()
  override fun show(notice: BatteryNotice, strings: Strings) {
    events += Shown(notice)
  }
  override fun clear() {
    events += Cleared
  }
}
