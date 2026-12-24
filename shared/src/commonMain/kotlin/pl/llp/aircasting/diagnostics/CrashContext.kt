package pl.llp.aircasting.diagnostics

import co.touchlab.kermit.Logger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import pl.llp.aircasting.bluetooth.AirBeamDevice
import pl.llp.aircasting.bluetooth.DiscoveredAirBeam
import pl.llp.aircasting.bluetooth.LinkState
import pl.llp.aircasting.recording.FixQuality
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Keeps the report keys current: what the app was doing when it crashed or logged an error.
 * An AirBeam and the microphone can record at once, so each has its own session key.
 */
class CrashContext(
  private val reporter: CrashReporter,
  private val link: Flow<LinkState>,
  private val airBeamSession: Flow<String?>,
  private val micSession: Flow<String?>,
  private val account: Flow<Long?>,
  /** [pl.llp.aircasting.recording.storage.SyncActivity.phase]. */
  private val sync: Flow<String>,
  /** The connected AirBeam's; read when the link connects. */
  private val mtu: () -> Int?,
  private val countPending: suspend () -> Long,
  /** Fixed readings from AirBeam storage. For a Mini V2, which wipes itself, the phone has the only copy. */
  private val countPendingFixed: suspend () -> Long,
  private val lastFix: () -> FixQuality?,
  /** Polled: while recording the count and the GPS change every second, too often to observe for a report key. */
  private val pollInterval: Duration = 1.minutes,
) {
  /** Never returns; launched once for the life of the process. */
  suspend fun run(): Unit = coroutineScope {
    launch { link.collect(::describe) }
    launch { airBeamSession.collect { reporter.setKey("airbeam_session", it ?: "none") } }
    launch { micSession.collect { reporter.setKey("mic_session", it ?: "none") } }
    launch { sync.collect { reporter.setKey("sync", it) } }
    launch { account.collect(reporter::setAccount) }
    launch { followGps() }
    while (true) {
      reporter.setKey("pending_uploads", countPending().toString())
      reporter.setKey("pending_fixed_uploads", countPendingFixed().toString())
      delay(pollInterval)
    }
  }

  /** Also logged, so a problem report sent after the recording still shows how the GPS did during it. */
  private suspend fun followGps() {
    combine(airBeamSession, micSession) { airBeam, mic -> airBeam != null || mic != null }
      .distinctUntilChanged()
      .collectLatest { recording ->
        if (!recording) return@collectLatest reporter.setKey("gps", "off")
        while (true) {
          val quality = lastFix().describe()
          reporter.setKey("gps", quality)
          log.d { quality }
          delay(pollInterval)
        }
      }
  }

  /** `airbeam`, `airbeam_id` and `mtu` are the last one we talked to: they stay after a failure, when the state no longer names it. */
  private fun describe(state: LinkState) {
    val (name, target) = when (state) {
      LinkState.Idle -> "Idle" to null
      is LinkState.Connecting -> "Connecting" to state.target
      is LinkState.Connected -> "Connected" to state.target
      is LinkState.Reconnecting -> "Reconnecting" to state.target
      is LinkState.Failed -> "Failed ${state.reason}" to null
    }
    reporter.setKey("link", name)
    if (state is LinkState.Connected) reporter.setKey("mtu", mtu()?.toString() ?: "unknown")
    target?.let {
      reporter.setKey("airbeam", it.label)
      reporter.setKey("airbeam_id", it.hardwareId ?: "unknown")
    }
  }
}

private val log = Logger.withTag("Gps")

/** Never where the fix is. */
private fun FixQuality?.describe(): String {
  if (this == null) return "no fix"
  val accuracy = accuracyMeters?.let { "${it.roundToInt()} m" } ?: "unknown"
  return "fix ${age.inWholeSeconds.seconds} old, accuracy $accuracy"
}

/**
 * `24587CACA6B4` from `AirBeamMini:24587CACA6B4`: the same on every phone, unlike [DiscoveredAirBeam.id],
 * which iOS makes up per install (DOMAIN_KNOWLEDGE.md "Device identity").
 */
private val DiscoveredAirBeam.hardwareId: String?
  get() = name.split(':', '-', limit = 2).getOrNull(1)

/** Not the stored `model`, which says "AirBeamMini" for both firmware generations. */
private val DiscoveredAirBeam.label: String
  get() = when (device) {
    AirBeamDevice.AirBeam2 -> "AirBeam2"
    AirBeamDevice.AirBeam3 -> "AirBeam3"
    AirBeamDevice.Mini.V1 -> "AirBeam Mini V1"
    AirBeamDevice.Mini.V2 -> "AirBeam Mini V2"
  }
