package pl.llp.aircasting.data.network

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.tokenOrNull
import pl.llp.aircasting.domain.session.SessionsRefresh
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * When the authoritative list walks run (docs/SYNC.md §3): both lists in parallel, one walk at a time.
 * Automatic triggers are throttled to one per [minInterval] after a complete walk; pull-to-refresh isn't.
 * [fixed] and [mobile] are the two `syncAll`s: each reports whether it completed, never throws.
 */
class SessionsWalk(
  private val fixed: suspend () -> Boolean,
  private val mobile: suspend () -> Boolean,
  private val auth: AuthSession,
  private val clock: Clock,
  private val minInterval: Duration = 10.minutes,
) : SessionsRefresh {
  private val mutex = Mutex()
  private var lastComplete: Instant? = null
  /** Walks finished so far: a trigger that waited on the lock sees it moved. */
  @Volatile private var finishedWalks = 0
  /** The token the last walk ran with: it covers a waiting trigger only for that same account. */
  private var lastWalkToken: String? = null
  private val _walking = MutableStateFlow(false)

  override val refreshing: StateFlow<Boolean> = _walking.asStateFlow()

  override suspend fun refreshIfStale() = walk(force = false)

  override suspend fun refreshNow() = walk(force = true)

  /**
   * Never returns: walks at once for whoever is signed in, at launch and on every sign-in. Forced: the
   * throttle may still hold the previous account's walk.
   */
  suspend fun walkOnEverySignIn() {
    auth.state.map { it.tokenOrNull }.distinctUntilChanged().filterNotNull().collect { refreshNow() }
  }

  private suspend fun walk(force: Boolean) {
    val finishedBefore = finishedWalks
    val token = auth.state.value.tokenOrNull
    mutex.withLock {
      // A walk for this same account ran while this one waited on the lock: it covers this trigger.
      // One for the previous account doesn't: a sign in must walk for the new one.
      if (finishedWalks != finishedBefore && lastWalkToken == token) return
      if (!force && lastComplete?.let { clock.now() - it < minInterval } == true) return
      _walking.value = true
      lastWalkToken = auth.state.value.tokenOrNull
      try {
        val complete = coroutineScope {
          val fixedDone = async { fixed() }
          val mobileDone = async { mobile() }
          fixedDone.await() and mobileDone.await()
        }
        if (complete) lastComplete = clock.now()
      } finally {
        finishedWalks++
        _walking.value = false
      }
    }
  }
}
