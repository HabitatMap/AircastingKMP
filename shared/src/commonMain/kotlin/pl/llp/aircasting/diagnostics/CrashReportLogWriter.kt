package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Severity
import io.ktor.client.plugins.ResponseException
import io.ktor.serialization.ContentConvertException
import kotlinx.serialization.SerializationException

/**
 * Feeds every Kermit logger into crash reporting: Info and above become breadcrumbs, and Error is also
 * reported as a non-fatal. So log an expected failure (offline, a refused password) as a warning:
 * every non-fatal uploads the log files too.
 */
class CrashReportLogWriter(private val reporter: CrashReporter) : LogWriter() {

  override fun isLoggable(tag: String, severity: Severity) = severity >= Severity.Info

  override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
    reporter.log(logLine(severity, message, tag, throwable))
    if (severity < Severity.Error) return
    reporter.record(if (throwable == null || throwable.quotesPayload()) LoggedError("$tag: ${message.with(throwable)}") else throwable)
  }
}

/** `W/Upload: upload failed (IllegalStateException)`: a log line as it leaves the phone, in a report or the log file. */
internal fun logLine(severity: Severity, message: String, tag: String, throwable: Throwable?) =
  "${severity.name.first()}/$tag: ${message.with(throwable)}"

private fun String.with(throwable: Throwable?) = if (throwable == null) this else "$this (${throwable.summary()})"

/** Never the exception's own message: it can quote user data. */
private fun Throwable.summary(): String {
  val type = this::class.simpleName ?: "Throwable"
  return if (this is ResponseException) "$type ${response.status.value}" else type
}

/** Ktor and kotlinx.serialization put the response body in the message; a body can hold an email or a token. */
private fun Throwable.quotesPayload(): Boolean = generateSequence(this) { it.cause }
  .any { it is ResponseException || it is ContentConvertException || it is SerializationException }
