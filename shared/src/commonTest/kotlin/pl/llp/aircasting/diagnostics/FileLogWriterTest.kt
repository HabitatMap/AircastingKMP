package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger
import co.touchlab.kermit.loggerConfigInit
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.active.FixedClock
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class FileLogWriterTest {
  private val dir = newTemporaryDirectory()
  private val file = LogFile(dir)
  private val clock = FixedClock(Instant.parse("2026-12-21T10:15:30Z"))

  @AfterTest
  fun deleteDirectory() = deleteRecursively(dir)

  private fun TestScope.logger(tag: String) =
    Logger(loggerConfigInit(FileLogWriter(file, backgroundScope, clock)), tag = tag)

  private fun written() = file.paths().joinToString("", transform = ::read)

  @Test
  fun `debug and above are written with time severity and tag`() = runTest {
    val log = logger("BleMtu")

    log.d { "MTU negotiated: 247" }
    log.w { "MTU refused" }
    runCurrent()

    assertEquals(
      "2026-12-21T10:15:30Z D/BleMtu: MTU negotiated: 247\n2026-12-21T10:15:30Z W/BleMtu: MTU refused\n",
      written(),
    )
  }

  @Test
  fun `verbose lines stay out of the file`() = runTest {
    logger("Ble").v { "raw frame" }
    runCurrent()

    assertEquals("", written())
  }

  @Test
  fun `an exception is written as its type and never its message`() = runTest {
    logger("Upload").w(IllegalStateException("token abc for someone@example.org")) { "upload failed" }
    runCurrent()

    assertEquals("2026-12-21T10:15:30Z W/Upload: upload failed (IllegalStateException)\n", written())
  }
}
