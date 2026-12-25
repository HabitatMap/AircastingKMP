package pl.llp.aircasting.recording

import co.touchlab.kermit.Severity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.DeviceId
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.FakeAirBeamLink
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.bluetooth.SensorReading
import pl.llp.aircasting.bluetooth.storage.DownloadFailure
import pl.llp.aircasting.data.local.LocalMeasurementRepository
import pl.llp.aircasting.data.local.LocalMeasurementStreamRepository
import pl.llp.aircasting.data.local.LocalSessionRepository
import pl.llp.aircasting.data.local.LocalUploadOutbox
import pl.llp.aircasting.data.local.testDatabase
import pl.llp.aircasting.diagnostics.RecordedLog
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.recording.storage.SyncFailure
import pl.llp.aircasting.recording.storage.SyncOutcome
import pl.llp.aircasting.recording.storage.SyncState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SessionFinisherTest {
  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries, Dispatchers.Unconfined)
  private val streams = LocalMeasurementStreamRepository(db.measurementStreamQueries, Dispatchers.Unconfined)
  private val measurements = LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries, Dispatchers.Unconfined)
  private val outbox = LocalUploadOutbox(db.pendingUploadQueries, Dispatchers.Unconfined)
  private val link = FakeAirBeamLink()
  private val start = Instant.parse("2026-12-24T10:00:00Z")
  private var now = start
  private val clock = object : Clock {
    override fun now() = now
  }
  private val engine =
    RecordingEngine(link, sessions, streams, measurements, Still, QuietHost, clock, TimeZone.UTC)
  private val miniV2 = DiscoveredAirBeam(DeviceId("id"), "AirBeamMini-1234", AirBeamDevice.Mini.V2)

  private val engineLog = RecordedLog("RecordingEngine")
  private val finisherLog = RecordedLog("SessionFinisher")

  @BeforeTest
  fun listenToTheLog() {
    engineLog.start()
    finisherLog.start()
  }

  @AfterTest
  fun stopListening() {
    engineLog.stop()
    finisherLog.stop()
  }

  private fun TestScope.finisher() = SessionFinisher(engine, link, sessions, backgroundScope)

  private suspend fun TestScope.recordingOn(target: DiscoveredAirBeam = miniV2): String {
    backgroundScope.launch { engine.run() }
    link.state.value = LinkState.Connected(target)
    runCurrent()
    engine.start(target, NewSessionDetails("Walk", emptyList()))
    return link.configured.last().uuid.toString()
  }

  /** The AirBeam was out of reach from the start until [offline] later; it now replays that, newest first. */
  private fun TestScope.reconnectAfter(offline: Duration, target: DiscoveredAirBeam = miniV2) {
    link.state.value = LinkState.Reconnecting(target, 1)
    runCurrent()
    now = start + offline
    link.state.value = LinkState.Connected(target)
    runCurrent()
  }

  private fun replay(at: Duration) = link.send(SensorReading("AirBeamMini-PM2.5", "µg/m³", 9.0, start + at))

  private suspend fun savedTimes(uuid: String) = outbox.pending(uuid, limit = 100).map { it.time - start }.sorted()
  private suspend fun status(uuid: String) = sessions.find(uuid)!!.status

  /** Hardware run 2026-12-24: 53 of 54 minutes were discarded by a finish 3 s after the reconnect. */
  @Test
  fun `what the airbeam still replays is saved before the session is finished`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)

    finisher().finish(uuid)
    advanceTimeBy(1.seconds) // hardware: the first chunk comes a second after the reconnect
    replay(49.minutes)
    replay(30.minutes)
    advanceTimeBy(2900.milliseconds)
    replay(1.minutes)
    advanceTimeBy(2900.milliseconds)
    assertEquals(SessionStatus.RECORDING, status(uuid))
    assertEquals(emptyList(), link.sessionsEndedWhile)

    advanceTimeBy(1.seconds)
    assertEquals(listOf(1.minutes, 30.minutes, 49.minutes), savedTimes(uuid))
    assertEquals(SessionStatus.FINISHED, status(uuid))
    assertIs<LinkState.Connected>(link.sessionsEndedWhile.single()) // 0x11, before the disconnect
    assertEquals(LinkState.Idle, link.state.value)
  }

  /** Active sync already delivers the backlog; 0x16 mid-session also runs twice (hardware run 2026-12-25). */
  @Test
  fun `finishing never starts a storage sync`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)

    finisher().finish(uuid)
    advanceTimeBy(10.seconds)

    assertEquals(SessionStatus.FINISHED, status(uuid))
    assertEquals(0, link.downloads)
  }

  @Test
  fun `a session with nothing left to replay finishes at once`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)
    advanceTimeBy(4.seconds)
    val finisher = finisher()

    finisher.finish(uuid)

    assertEquals(SessionStatus.FINISHED, status(uuid))
    assertEquals(FinishingSession(), finisher.state.value)
  }

  @Test
  fun `a replay that goes on after a pause is waited for again`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)
    advanceTimeBy(4.seconds)
    replay(49.minutes)
    runCurrent()

    finisher().finish(uuid)
    assertEquals(SessionStatus.RECORDING, status(uuid))

    advanceTimeBy(4.seconds)
    assertEquals(SessionStatus.FINISHED, status(uuid))
  }

  @Test
  fun `a session that never lost its airbeam finishes at once`() = runTest {
    val uuid = recordingOn()

    finisher().finish(uuid)

    assertEquals(SessionStatus.FINISHED, status(uuid))
  }

  @Test
  fun `a short replay shows no dialog`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(20.seconds)
    val finisher = finisher()
    val shown = mutableListOf<FinishingSession>()
    backgroundScope.launch { finisher.state.collect { shown += it } }

    finisher.finish(uuid)
    advanceTimeBy(1.seconds)
    replay(10.seconds)
    replay(1.seconds)
    advanceTimeBy(5.seconds)

    assertEquals(SessionStatus.FINISHED, status(uuid))
    assertTrue(shown.all { it.sync == null })
  }

  @Test
  fun `a longer replay shows its progress and stays until closed`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(100.minutes)
    val finisher = finisher()

    finisher.finish(uuid)
    advanceTimeBy(900.milliseconds)
    assertNull(finisher.state.value.sync)
    replay(40.minutes)
    advanceTimeBy(200.milliseconds)
    assertEquals(60, assertIs<SyncState.DownloadingV2>(finisher.state.value.sync).percent)

    advanceTimeBy(5.seconds)
    assertEquals(SyncState.Done(SyncOutcome.Cleared, unplug = false), finisher.state.value.sync)
    finisher.close()
    assertEquals(FinishingSession(), finisher.state.value)
  }

  /** The AirBeam still has the rest, so nothing is wiped and the session stays open. */
  @Test
  fun `losing the airbeam during the replay is shown and leaves the session open`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)
    val finisher = finisher()

    finisher.finish(uuid)
    advanceTimeBy(500.milliseconds)
    link.state.value = LinkState.Reconnecting(miniV2, 1)
    advanceTimeBy(5.seconds)

    assertEquals(SyncState.Failed(SyncFailure.Download(DownloadFailure.LinkLost)), finisher.state.value.sync)
    assertEquals(SessionStatus.DISCONNECTED, status(uuid))
    assertEquals(emptyList(), link.sessionsEndedWhile)
  }

  @Test
  fun `discarding keeps what arrived and wipes the airbeam and finishes`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)
    val finisher = finisher()
    finisher.finish(uuid)
    replay(49.minutes)
    advanceTimeBy(2.seconds)

    finisher.discard()

    assertIs<LinkState.Connected>(link.sessionsEndedWhile.single())
    assertEquals(listOf(49.minutes), savedTimes(uuid))
    assertEquals(SessionStatus.FINISHED, status(uuid))
    assertNull(finisher.state.value.sync)
  }

  @Test
  fun `an airbeam3 session finishes at once even after a reconnect`() = runTest {
    val airBeam3 = DiscoveredAirBeam(DeviceId("id"), "AirBeam3-1234", AirBeamDevice.AirBeam3)
    val uuid = recordingOn(airBeam3)
    reconnectAfter(50.minutes, airBeam3)

    finisher().finish(uuid)

    assertEquals(SessionStatus.FINISHED, status(uuid))
  }

  @Test
  fun `a session that lost its airbeam finishes at once`() = runTest {
    val uuid = recordingOn()
    link.state.value = LinkState.Reconnecting(miniV2, 1)
    runCurrent()

    finisher().finish(uuid)

    assertEquals(SessionStatus.FINISHED, status(uuid))
  }

  @Test
  fun `a finish that waited is logged with what the replay brought`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)

    finisher().finish(uuid)
    replay(49.minutes)
    replay(1.minutes)
    advanceTimeBy(4.seconds)

    assertEquals(listOf("$uuid: waiting for Active sync before finishing"), finisherLog.at(Severity.Info))
    assertTrue("$uuid: Active sync quiet, 2 readings saved, back to ${start + 1.minutes}, missing since $start" in engineLog.at(Severity.Info))
    assertEquals(emptyList(), engineLog.at(Severity.Warn))
  }

  /** Readings lost by choice must not look like a bug in a report. */
  @Test
  fun `a discard is logged with how far the replay got`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)
    val finisher = finisher()
    finisher.finish(uuid)
    replay(49.minutes)
    advanceTimeBy(2.seconds)

    finisher.discard()

    assertEquals("$uuid: user discards the rest of Active sync", finisherLog.at(Severity.Info).last())
    assertEquals(
      listOf("$uuid: Active sync interrupted, 1 readings saved, back to ${start + 49.minutes}, missing since $start"),
      engineLog.at(Severity.Warn),
    )
  }

  @Test
  fun `a drop during the replay is logged once and so is the finish it stopped`() = runTest {
    val uuid = recordingOn()
    reconnectAfter(50.minutes)
    finisher().finish(uuid)
    replay(49.minutes)
    runCurrent()

    repeat(3) {
      link.state.value = LinkState.Reconnecting(miniV2, it + 1)
      runCurrent()
    }

    assertEquals(
      listOf("$uuid: Active sync interrupted, 1 readings saved, back to ${start + 49.minutes}, missing since $start"),
      engineLog.at(Severity.Warn),
    )
    assertEquals(listOf("$uuid: not finished, the AirBeam dropped during Active sync"), finisherLog.at(Severity.Warn))
  }

  @Test
  fun `a finish with nothing to replay logs no wait`() = runTest {
    finisher().finish(recordingOn())

    assertEquals(emptyList(), finisherLog.at(Severity.Info))
    assertEquals(emptyList(), engineLog.at(Severity.Warn))
  }
}

private object Still : PhoneLocation {
  override fun latest() = GeoLocation(50.0, 19.9)
  override suspend fun track() = Unit
  override suspend fun awaitFix() = GeoLocation(50.0, 19.9)
}

private object QuietHost : BackgroundSessionHost {
  override fun start() = Unit
  override fun stop() = Unit
}
