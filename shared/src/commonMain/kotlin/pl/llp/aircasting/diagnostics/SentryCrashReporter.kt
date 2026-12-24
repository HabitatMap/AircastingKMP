package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger
import io.sentry.kotlin.multiplatform.Attachment
import io.sentry.kotlin.multiplatform.Sentry
import io.sentry.kotlin.multiplatform.protocol.Breadcrumb
import io.sentry.kotlin.multiplatform.protocol.User
import pl.llp.aircasting.AppEnvironment

/**
 * Project habitatmap/aircasting-mobile, for both apps. A DSN only lets the app send events, so it is safe
 * in this public repo.
 */
private const val SentryDsn = "https://c100d7ae0eb8021946e4c6f521c917e4@o4507334630572032.ingest.us.sentry.io/4512621323812864"

/**
 * @param environment its id (`debug`, `qa` or `release`) is what the Sentry UI filters by.
 * @param release e.g. `pl.llp.aircasting@5.4.1-exp+312`. Sentry KMP 0.30.0 replaces the release the platform
 * SDK would find itself with this option, so leaving it out sends no release at all.
 */
class SentrySettings(val environment: AppEnvironment, val release: String, val logFile: LogFile)

/** On iOS this also reports uncaught Kotlin exceptions with their Kotlin stack traces. */
internal fun startSentry(settings: SentrySettings): CrashReporter {
  Sentry.init { options ->
    options.dsn = SentryDsn
    options.environment = settings.environment.id
    options.release = settings.release
    // Off, or a Kotlin exception that escapes into iOS code (a dispatch block, a UIKit callback) is reported
    // as an unnamed C++ exception before the SDK's Kotlin hook sees it. A real C++ crash still shows up, as
    // a signal. No effect on Android.
    options.enableUnhandledCppExceptionMonitoring = false
    options.beforeBreadcrumb = ::withoutRequests
    // Off, or iOS sends an event with the same host and query for every 5xx answer.
    options.enableCaptureFailedRequests = false
  }
  // Read when an event is captured, so each report carries the log as it is then. A file that does not
  // exist yet (no rotation so far) is skipped.
  Sentry.configureScope { scope ->
    settings.logFile.files.forEach { scope.addAttachment(Attachment(it.toString(), it.name, "text/plain")) }
  }
  // Marks each launch in the log file, which keeps lines across restarts.
  Logger.withTag("App").i { "started ${settings.release} (${settings.environment.id})" }
  return SentryCrashReporter
}

/**
 * Drops the requests Sentry records by itself on iOS. They carry the host and the query, which can hold the
 * user's email (session export), the map area they look at, or their custom data server.
 */
internal fun withoutRequests(crumb: Breadcrumb): Breadcrumb? = crumb.takeUnless { it.category == "http" }

private object SentryCrashReporter : CrashReporter {
  override fun log(message: String) = Sentry.addBreadcrumb(Breadcrumb(message = message))
  override fun record(failure: Throwable) {
    Sentry.captureException(failure.startingAtCaller())
  }
  // Tags, not contexts: Sentry can search and chart issues by them, e.g. every crash while Reconnecting.
  override fun setKey(key: String, value: String) = Sentry.configureScope { it.setTag(key, value) }
  override fun setAccount(id: Long?) = Sentry.setUser(id?.let { User(id = it.toString()) })
}
