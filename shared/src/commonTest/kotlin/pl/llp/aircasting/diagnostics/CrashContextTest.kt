package pl.llp.aircasting.diagnostics

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.FailureReason
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.recording.FixQuality
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class CrashContextTest {
  private val reporter = FakeCrashReporter()
  private val link = MutableStateFlow<LinkState>(LinkState.Idle)
  private val airBeamSession = MutableStateFlow<String?>(null)
  private val micSession = MutableStateFlow<String?>(null)
  private val account = MutableStateFlow<Long?>(null)
  private val sync = MutableStateFlow("off")
  private var mtu: Int? = null
  private var pending = 0L
  private var pendingFixed = 0L
  private var fix: FixQuality? = null
  private val context = CrashContext(
    reporter, link, airBeamSession, micSession, account, sync,
    mtu = { mtu }, countPending = { pending }, countPendingFixed = { pendingFixed }, lastFix = { fix },
  )

  private val mini = DiscoveredAirBeam(DeviceId("AA:BB"), "AirBeamMini:aabb", AirBeamDevice.Mini.V2)

  private fun TestScope.start() {
    backgroundScope.launch { context.run() }
    runCurrent()
  }

  @Test
  fun `an app doing nothing says so`() = runTest {
    start()

    assertEquals(
      mapOf(
        "link" to "Idle", "airbeam_session" to "none", "mic_session" to "none", "sync" to "off",
        "pending_uploads" to "0", "pending_fixed_uploads" to "0", "gps" to "off",
      ),
      reporter.keys,
    )
  }

  @Test
  fun `the link state comes with the AirBeam it is about`() = runTest {
    start()

    link.value = LinkState.Reconnecting(mini, attempt = 3)
    runCurrent()

    assertEquals("Reconnecting", reporter.keys["link"])
    assertEquals("AirBeam Mini V2", reporter.keys["airbeam"])
  }

  @Test
  fun `a failed link says why and still names the last AirBeam`() = runTest {
    start()

    link.value = LinkState.Connecting(mini)
    runCurrent()
    link.value = LinkState.Failed(FailureReason.ConnectionLost)
    runCurrent()

    assertEquals("Failed ConnectionLost", reporter.keys["link"])
    assertEquals("AirBeam Mini V2", reporter.keys["airbeam"])
  }

  @Test
  fun `the AirBeam is identified by its hardware id and not the Bluetooth address`() = runTest {
    start()

    link.value = LinkState.Connected(mini)
    runCurrent()

    assertEquals("aabb", reporter.keys["airbeam_id"])
    assertFalse(reporter.keys.values.any { "AA:BB" in it })
  }

  @Test
  fun `an AirBeam whose name carries no id does not keep the id of the one before`() = runTest {
    start()

    link.value = LinkState.Connected(mini)
    runCurrent()
    link.value = LinkState.Connected(mini.copy(name = "AirBeamMini"))
    runCurrent()

    assertEquals("unknown", reporter.keys["airbeam_id"])
  }

  @Test
  fun `an AirBeam and the microphone can record at once`() = runTest {
    start()

    airBeamSession.value = "s1"
    micSession.value = "s2"
    runCurrent()
    assertEquals("s1" to "s2", reporter.keys["airbeam_session"] to reporter.keys["mic_session"])

    airBeamSession.value = null
    runCurrent()
    assertEquals("none" to "s2", reporter.keys["airbeam_session"] to reporter.keys["mic_session"])
  }

  @Test
  fun `the pending count is refreshed every minute`() = runTest {
    start()

    pending = 340
    pendingFixed = 12
    advanceTimeBy(1.minutes)
    runCurrent()

    assertEquals("340", reporter.keys["pending_uploads"])
    assertEquals("12", reporter.keys["pending_fixed_uploads"])
  }

  @Test
  fun `the storage sync phase is followed`() = runTest {
    start()

    sync.value = "downloading Mobile"
    runCurrent()

    assertEquals("downloading Mobile", reporter.keys["sync"])
  }

  @Test
  fun `the MTU is the one of each connection and stays after it drops`() = runTest {
    start()

    mtu = 185
    link.value = LinkState.Connected(mini)
    runCurrent()
    mtu = null
    link.value = LinkState.Failed(FailureReason.ConnectionLost)
    runCurrent()
    assertEquals("185", reporter.keys["mtu"])

    link.value = LinkState.Connected(mini)
    runCurrent()
    assertEquals("unknown", reporter.keys["mtu"])
  }

  @Test
  fun `the gps quality is refreshed every minute while recording`() = runTest {
    start()

    micSession.value = "s2"
    runCurrent()
    assertEquals("no fix", reporter.keys["gps"])

    fix = FixQuality(age = 3.seconds, accuracyMeters = 12.4)
    advanceTimeBy(1.minutes)
    runCurrent()
    assertEquals("fix 3s old, accuracy 12 m", reporter.keys["gps"])

    fix = FixQuality(age = 63.seconds, accuracyMeters = null)
    advanceTimeBy(1.minutes)
    runCurrent()
    assertEquals("fix 1m 3s old, accuracy unknown", reporter.keys["gps"])

    micSession.value = null
    runCurrent()
    assertEquals("off", reporter.keys["gps"])
  }

  @Test
  fun `reports carry the signed in account until sign out`() = runTest {
    account.value = 42
    start()
    assertEquals(42L, reporter.account)

    account.value = null
    runCurrent()
    assertEquals(null, reporter.account)
  }
}
