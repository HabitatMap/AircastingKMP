package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity

/** Collects what classes log under [tag] through the global Logger, between [start] and [stop]. */
class RecordedLog(private val tag: String) : LogWriter() {
  private val lines = mutableListOf<Pair<Severity, String>>()

  fun start() = Logger.addLogWriter(this)
  fun stop() = Logger.setLogWriters(Logger.config.logWriterList - this)
  fun at(severity: Severity) = lines.filter { it.first == severity }.map { it.second }

  override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
    if (tag == this.tag) lines += severity to message
  }
}
