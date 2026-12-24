package pl.llp.aircasting.diagnostics

/** The crash-reporting backend. An interface, not `expect`, so shared code can be tested with a fake. */
interface CrashReporter {
  /** Leaves a breadcrumb; it is only uploaded along with the next crash or [record]ed failure. */
  fun log(message: String)

  /** Reports a failure the app survived. */
  fun record(failure: Throwable)

  /** Attached to every later crash and [record]ed failure, until set again. */
  fun setKey(key: String, value: String)

  /** Whose reports these are from now on; null goes back to the install's random id. */
  fun setAccount(id: Long?)
}

/**
 * For a [LoggedError], drops the logging frames from the top of the trace, so each log call site groups as
 * its own issue. Every other throwable is left as it is.
 */
internal expect fun Throwable.startingAtCaller(): Throwable

/** Stands in for an error that was logged without an exception, or whose exception must not be uploaded. */
class LoggedError(message: String) : Exception(message)
