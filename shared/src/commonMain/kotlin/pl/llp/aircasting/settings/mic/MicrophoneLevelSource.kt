package pl.llp.aircasting.settings.mic

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Sample rate the legacy reader used; kept so ported dB readings stay comparable. */
internal const val SampleRateHz = 44_100

internal const val LevelBlockSamples = SampleRateHz / 10

interface MicrophoneLevelSource {
  fun levels(): Flow<Double>
}

/** How long a just-opened mic needs before its levels are real. */
private val MicWarmUp = 1.seconds

/**
 * Drops what the mic reads in its first second. A just-opened mic delivers near-silent blocks
 * while it settles (about -95 dBFS, i.e. 5 dB at the default calibration), so a session would open
 * on impossibly low readings. Legacy hid this by averaging half-second blocks; ours are 100 ms.
 */
fun Flow<Double>.skipWarmUp(clock: Clock): Flow<Double> = flow {
  val start = clock.now()
  collect { level -> if (clock.now() - start >= MicWarmUp) emit(level) }
}

/**
 * One reading per wall-clock second: the first block of each new second (legacy
 * `MicrophoneReader.isSecondTheSame`). Recording and the calibration sheet both use it, so the
 * live reading ticks as a session records.
 */
fun Flow<Double>.firstOfEachSecond(clock: Clock): Flow<Pair<Instant, Double>> = flow {
  var lastSecond: Long? = null
  collect { level ->
    val now = clock.now()
    if (now.epochSeconds == lastSecond) return@collect
    lastSecond = now.epochSeconds
    emit(now to level)
  }
}
