package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger
import io.sentry.kotlin.multiplatform.Attachment
import io.sentry.kotlin.multiplatform.Sentry
import io.sentry.kotlin.multiplatform.SentryLevel
import io.sentry.kotlin.multiplatform.protocol.UserFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Sends what the user wrote about a problem to the team, with the app's log. */
fun interface ProblemReporter {
  /** @param email where to reply; null unless the user chose to include it. */
  fun report(note: String, email: String?)
}

/**
 * A "Problem report" event, which carries the log files like every Sentry event, and a summary of the
 * newest [recordings], with the note as its user feedback: Sentry lists it under User Feedback. Sentry keeps
 * it on the phone while offline.
 */
class SentryProblemReporter(
  private val recordings: suspend () -> String,
  /** Outlives the screen: the summary takes a moment, and leaving Help must not lose the report. */
  private val scope: CoroutineScope,
) : ProblemReporter {
  override fun report(note: String, email: String?) {
    scope.launch { send(note, email, summary()) }
  }

  /** A report without its summary still beats no report. */
  private suspend fun summary(): String = runCatching { recordings() }.getOrElse {
    Logger.withTag("ProblemReport").w(it) { "no recordings summary" }
    "summary failed: ${it::class.simpleName}"
  }

  private fun send(note: String, email: String?, summary: String) {
    val event = Sentry.captureMessage("Problem report") {
      it.level = SentryLevel.INFO
      it.addAttachment(Attachment(summary.encodeToByteArray(), "recordings.txt", "text/plain"))
    }
    Sentry.captureUserFeedback(
      UserFeedback(event).apply {
        comments = note
        this.email = email
      },
    )
  }
}
