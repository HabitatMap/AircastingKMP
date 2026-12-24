package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import pl.llp.aircasting.AppEnvironment

/** Sends crashes and logs to Sentry from now on. */
fun startCrashReporting(environment: AppEnvironment, logFile: LogFile): CrashReporter {
  val bundle = NSBundle.mainBundle
  val version = bundle.objectForInfoDictionaryKey("CFBundleShortVersionString")
  val build = bundle.objectForInfoDictionaryKey("CFBundleVersion")
  return startSentry(
    SentrySettings(
      environment = environment,
      release = "${bundle.bundleIdentifier}@$version+$build",
      logFile = logFile,
    ),
  ).also { Logger.addLogWriter(CrashReportLogWriter(it)) }
}

/** Library/Caches/logs: not backed up. iOS may clear it when storage runs low, which a log can afford. */
fun logDirectory(): String =
  "${NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first()}/logs"

// Kotlin/Native traces are addresses that Sentry symbolicates on its side; we cannot trim them here.
internal actual fun Throwable.startingAtCaller(): Throwable = this
