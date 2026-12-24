package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger

/** Sends crashes and logs to Sentry from now on. */
fun startCrashReporting(settings: SentrySettings): CrashReporter =
  startSentry(settings).also { Logger.addLogWriter(CrashReportLogWriter(it)) }

/**
 * A [LoggedError] is created inside the log writer, so all of them would share their top frames and
 * Sentry would group them as one issue. Drop the logging frames: the trace starts at the log call.
 */
internal actual fun Throwable.startingAtCaller(): Throwable = apply {
  if (this !is LoggedError) return@apply
  stackTrace = stackTrace.dropWhile { frame -> LoggingPackages.any(frame.className::startsWith) }.toTypedArray()
}

private val LoggingPackages = listOf("co.touchlab.kermit.", "pl.llp.aircasting.diagnostics.")
