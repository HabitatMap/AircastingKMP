package pl.llp.aircasting.recording

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pl.llp.aircasting.domain.GeoLocation
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The phone's newest location fix, kept fresh by continuous tracking while the new-session wizard
 * is open and while a session records. Read once per measurement, so [latest] never waits.
 */
interface PhoneLocation {
  fun latest(): GeoLocation?

  /** Keeps [latest] fresh until cancelled. Concurrent trackers share one GPS session. */
  suspend fun track()

  /** The first fix of the running GPS session, never one left from an earlier one. Runs the GPS while waiting. */
  suspend fun awaitFix(): GeoLocation
}

/** @param accuracyMeters radius the phone is likely within; null when the platform gave none. */
data class LocationFix(val location: GeoLocation, val accuracyMeters: Double? = null)

/** How good the newest fix is, without saying where it is: safe to put in a report. */
data class FixQuality(val age: Duration, val accuracyMeters: Double?)

/** For diagnostics only. */
fun interface GpsMonitor {
  /** The fix that readings get right now, however old; null before the first one. */
  fun lastFix(): FixQuality?
}

/** How long the GPS outlives its last tracker, so the wizard can hand it to the engine without a restart. */
internal val GpsHandOff = 5.seconds

/**
 * How soon [TrackedPhoneLocation] re-collects fixes that ended. Android's end at once without
 * location permission, and the wizard asks for it while already tracking.
 */
internal val FixesRetry = 1.seconds

/** The shared half: platforms only supply [fixes], which run the GPS while collected. */
class TrackedPhoneLocation(
  fixes: Flow<LocationFix>,
  scope: CoroutineScope,
  private val clock: Clock,
) : PhoneLocation, GpsMonitor {
  private class Received(val fix: LocationFix, val at: Instant)

  private val newest = MutableStateFlow<Received?>(null)

  /**
   * One GPS session however many collect it; null until its first fix, and again once it stops.
   * Fixes that end are retried, so a permission granted mid-session starts the GPS.
   */
  private val live = flow {
    while (true) {
      // Received has no equals, so a StateFlow does not swallow a repeat of the same fix.
      emitAll(fixes.map { Received(it, clock.now()) })
      delay(FixesRetry)
    }
  }.stateIn(
    scope,
    SharingStarted.WhileSubscribed(GpsHandOff.inWholeMilliseconds, replayExpirationMillis = 0),
    null,
  )

  override fun latest() = newest.value?.fix?.location

  override fun lastFix() = newest.value?.let { FixQuality(clock.now() - it.at, it.fix.accuracyMeters) }

  override suspend fun track() {
    live.collect { received -> if (received != null) newest.value = received }
  }

  override suspend fun awaitFix() = live.filterNotNull().first().also { newest.value = it }.fix.location
}
