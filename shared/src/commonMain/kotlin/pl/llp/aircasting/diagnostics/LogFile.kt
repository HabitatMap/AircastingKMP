package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString
import kotlin.time.Clock

/**
 * Keeps Debug and above in a log file under [dir], from now on and across restarts: what a problem
 * report sends with it. Same privacy rules as crash reports: see docs/DIAGNOSTICS.md.
 */
fun startLogFile(dir: String): LogFile = LogFile(Path(dir)).also {
  Logger.addLogWriter(FileLogWriter(it, CoroutineScope(SupervisorJob() + Dispatchers.IO)))
}

/**
 * The phone's log, in two files: lines go to the current one until it holds [maxBytes], then it
 * replaces the previous one. So the log never takes more than twice [maxBytes], and always keeps at
 * least [maxBytes] of the latest lines.
 */
class LogFile(private val dir: Path, private val maxBytes: Long = 512 * 1024) {
  private val current = Path(dir, "aircasting.log")
  private val previous = Path(dir, "aircasting.1.log")

  fun append(text: String) {
    SystemFileSystem.createDirectories(dir)
    if ((SystemFileSystem.metadataOrNull(current)?.size ?: 0) >= maxBytes) {
      SystemFileSystem.delete(previous, mustExist = false)
      SystemFileSystem.atomicMove(current, previous)
    }
    SystemFileSystem.sink(current, append = true).buffered().use { it.writeString(text) }
  }

  /** Both files, oldest first, whether they exist yet or not. */
  val files: List<Path> get() = listOf(previous, current)

  /** The files that exist, oldest first. */
  fun paths(): List<Path> = files.filter(SystemFileSystem::exists)
}

/** Writes on [scope], never on the caller's thread: logging must not wait for the disk. */
class FileLogWriter(
  private val file: LogFile,
  scope: CoroutineScope,
  private val clock: Clock = Clock.System,
) : LogWriter() {
  // Bounded: if the disk stalls, the oldest unwritten lines go first rather than memory.
  private val lines = Channel<String>(capacity = 1_000, onBufferOverflow = BufferOverflow.DROP_OLDEST)

  init {
    scope.launch { for (line in lines) write(line) }
  }

  override fun isLoggable(tag: String, severity: Severity) = severity >= Severity.Debug

  override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
    lines.trySend("${clock.now()} ${logLine(severity, message, tag, throwable)}\n")
  }

  /** Writes [first] and every line queued behind it in one go. */
  private fun write(first: String) {
    val batch = buildString {
      append(first)
      while (true) append(lines.tryReceive().getOrNull() ?: break)
    }
    try {
      file.append(batch)
    } catch (_: IOException) {
      // Disk full or gone: drop the lines. Not logged: that line would come straight back here.
    }
  }
}
