package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger
import co.touchlab.kermit.loggerConfigInit
import pl.llp.aircasting.tracetest.logAnError
import kotlin.test.Test
import kotlin.test.assertEquals

class LoggedErrorTraceTest {
  @Test
  fun `a logged error points at the line that logged it`() {
    val reporter = FakeCrashReporter()

    logAnError(Logger(loggerConfigInit(CrashReportLogWriter(reporter)), tag = "Upload"))

    val reported = reporter.recorded.single().startingAtCaller()
    assertEquals("pl.llp.aircasting.tracetest.LogAnErrorKt", reported.stackTrace.first().className)
  }

  @Test
  fun `a real exception keeps its whole trace`() {
    val failure = IllegalStateException("boom")
    val trace = failure.stackTrace.toList()

    assertEquals(trace, failure.startingAtCaller().stackTrace.toList())
  }
}
