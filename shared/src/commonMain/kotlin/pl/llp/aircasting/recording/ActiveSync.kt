package pl.llp.aircasting.recording

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * A Mini V2 replaying what it stored while out of reach, over the reconnected link: the time between [from],
 * the last reading saved before the drop, and [until], the reconnect. It sends the newest first, so
 * [reached], the oldest one replayed so far, moves back from [until] to [from].
 */
data class ActiveSync(
  val uuid: String,
  val from: Instant,
  val until: Instant,
  val interval: Duration,
  val reached: Instant = until,
  /** How many have been saved. Makes each batch a new value, even one that reaches no further back. */
  val saved: Int = 0,
) {
  /** An estimate, never 100: the AirBeam doesn't say how much it holds or when it is done. */
  val percent: Int
    get() = if (until <= from) 99 else ((until - reached) / (until - from) * 100).toInt().coerceIn(0, 99)

  val remaining: Duration
    get() = ((reached - from) / interval / READINGS_PER_SECOND).seconds.coerceAtLeast(Duration.ZERO)

  /** For the log: what arrived, and up to where the gap would reach if nothing else does. */
  val summary: String get() = "$saved readings saved, back to $reached, missing since $from"
}

/** Measured on hardware (2026-12-24): 583 stored measurements in 4.1 s. */
private const val READINGS_PER_SECOND = 145.0
