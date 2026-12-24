package pl.llp.aircasting.recording.storage

import pl.llp.aircasting.bluetooth.storage.StorageEvent
import pl.llp.aircasting.bluetooth.storage.StorageStep
import pl.llp.aircasting.bluetooth.storage.V2SyncEstimate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Counts what one sync did, for a single log line: when readings are missing, it tells whether the AirBeam
 * never sent them, they came through corrupt, the phone had nowhere to put them, or they wait for upload.
 * Never a location, a value or the text of a line.
 *
 * @param estimate how long the download should take; Mini V2 only.
 */
internal class SyncReport(private val estimate: Duration?, timeSource: TimeSource = TimeSource.Monotonic) {
  private val started = timeSource.markNow()
  private var download: Duration? = null
  private val steps = linkedMapOf<StorageStep, Lines>()
  private var firstCorrupt: String? = null
  private var fileSizeBytes: Long? = null
  private var receivedBytes = 0L

  var mobile = MobileImportCount()
  var fixedQueued = 0

  /** Of the sessions in this sync; null when the upload was not reached. */
  var fixedLeft: Long? = null

  fun observe(event: StorageEvent) {
    when (event) {
      is StorageEvent.StepStarted -> lines(event.step).announced += event.reportedCount
      is StorageEvent.Record -> lines(event.step).received++
      is StorageEvent.Corrupt -> {
        lines(event.step).run { received++; corrupt++ }
        if (firstCorrupt == null) firstCorrupt = "${event.line.split(',').size} fields, ${event.line.length} characters"
      }
      is StorageEvent.SizeReported -> fileSizeBytes = event.fileSizeBytes
      is StorageEvent.Readings -> receivedBytes += V2SyncEstimate.chunkBytes(event.records)
      StorageEvent.Finished, is StorageEvent.Failed -> download = started.elapsedNow()
    }
  }

  /** @param ending how the sync ended, e.g. `Cleared`. */
  fun line(ending: String): String = buildList {
    val downloaded = download?.let { "download ${it.rounded()}" } ?: "download not finished"
    add("$ending in ${started.elapsedNow().rounded()}, $downloaded" + (estimate?.let { ", estimated $it" } ?: ""))
    steps.forEach { (step, it) -> add("$step ${it.received} of ${it.announced} lines, ${it.corrupt} corrupt") }
    firstCorrupt?.let { add("first corrupt line: $it") }
    fileSizeBytes?.let { add("$receivedBytes of $it bytes") }
    add("mobile readings: ${mobile.stored} stored, ${mobile.alreadyHere} already here, ${mobile.skipped} skipped")
    add("fixed readings: $fixedQueued queued" + (fixedLeft?.let { ", $it left" } ?: ""))
  }.joinToString("; ")

  private fun lines(step: StorageStep) = steps.getOrPut(step) { Lines() }

  private class Lines(var announced: Int = 0, var received: Int = 0, var corrupt: Int = 0)
}

private fun Duration.rounded() = inWholeSeconds.seconds
