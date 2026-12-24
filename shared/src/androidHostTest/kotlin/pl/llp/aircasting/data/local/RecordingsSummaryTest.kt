package pl.llp.aircasting.data.local

import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.domain.GeoLocation
import pl.llp.aircasting.domain.session.FixedReading
import pl.llp.aircasting.domain.session.Measurement
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class RecordingsSummaryTest {
  private val db = testDatabase()
  private val sessions = LocalSessionRepository(db.sessionQueries)
  private val streams = LocalMeasurementStreamRepository(db.measurementStreamQueries)
  private val measurements = LocalMeasurementRepository(db.measurementQueries, db.pendingUploadQueries)
  private val outbox = LocalUploadOutbox(db.pendingUploadQueries)
  private val summary = RecordingsSummary(db)

  private val t0 = Instant.parse("2026-12-20T10:00:00Z")

  private suspend fun record(uuid: String, start: Instant = t0) = sessions.insert(
    Session(
      uuid = uuid,
      type = SessionType.MOBILE,
      status = SessionStatus.RECORDING,
      name = "Walk to school",
      tags = listOf("home"),
      startTime = start,
      timeZone = "UTC",
      measurementInterval = 1.seconds,
      deviceModel = "AirBeamMini",
    )
  )

  @Test
  fun `a session shows its readings and longest gap and what is not uploaded`() = runTest {
    record("s1")
    val stream = streams.findOrCreate("s1", "AirBeam-PM2.5", "µg/m³")
    val rows = listOf(0.seconds, 1.seconds, 5.minutes, 5.minutes + 1.seconds).map { Measurement(stream, t0 + it, 12.0) }
    measurements.insertRecorded(rows)
    outbox.acknowledge(rows.take(1))
    sessions.finish("s1", t0 + 6.minutes)

    assertEquals(
      """
      s1: MOBILE FINISHED, AirBeamMini, every 1s
        2026-12-20T10:00:00Z to 2026-12-20T10:06:00Z, finished on the server: false, not uploaded: 3
        AirBeam-PM2.5: 4 readings, 2026-12-20T10:00:00Z to 2026-12-20T10:05:01Z, longest gap 4m 59s from 2026-12-20T10:00:01Z
      """.trimIndent(),
      summary.text(),
    )
  }

  @Test
  fun `a stream that got nothing is still listed`() = runTest {
    record("s1")
    streams.findOrCreate("s1", "AirBeam-RH", "%")

    assertTrue("AirBeam-RH: no readings" in summary.text())
    assertTrue("to now" in summary.text())
  }

  @Test
  fun `names and tags and locations and values stay out`() = runTest {
    record("s1")
    val stream = streams.findOrCreate("s1", "AirBeam-PM2.5", "µg/m³")
    measurements.insertRecorded(listOf(Measurement(stream, t0, 98.76, GeoLocation(50.06, 19.94))))

    val text = summary.text()

    listOf("Walk to school", "home", "50.06", "19.94", "98.76").forEach { assertFalse(it in text, "$it leaked") }
  }

  @Test
  fun `only the newest five sessions and none the user deleted`() = runTest {
    (1..7).forEach { record("s$it", t0 + it.days) }
    db.sessionQueries.markDeleted("s7")

    val listed = summary.text().lines().filterNot { it.startsWith(" ") }.map { it.substringBefore(':') }

    assertEquals(listOf("s6", "s5", "s4", "s3", "s2"), listed)
  }

  @Test
  fun `fixed readings waiting for upload are listed even for a session not on this phone`() = runTest {
    LocalFixedUploadQueue(db.fixedUploadQueueQueries).enqueue(
      listOf(0.minutes, 1.minutes, 2.minutes).map { FixedReading("f1", "AirBeam3-PM2.5", t0 + it, 98.76) }
    )

    assertEquals(
      """
      no sessions on this phone

      fixed readings from AirBeam storage, not uploaded:
        f1: 3 readings, 2026-12-20T10:00:00Z to 2026-12-20T10:02:00Z
      """.trimIndent(),
      summary.text(),
    )
  }

  @Test
  fun `a phone with no sessions says so`() = runTest {
    assertEquals("no sessions on this phone", summary.text())
  }
}
