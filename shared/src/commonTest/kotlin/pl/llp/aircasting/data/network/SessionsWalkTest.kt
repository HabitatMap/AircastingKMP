package pl.llp.aircasting.data.network

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class SessionsWalkTest {
  private val auth = StoredAuthSession(MapSettings())
  private var now = Instant.fromEpochMilliseconds(1_786_000_000_000)
  private val clock = object : Clock {
    override fun now() = now
  }
  private var fixedWalks = 0
  private var mobileWalks = 0
  private var fixedComplete = true
  /** When set, the fixed walk waits on it: a walk still running. */
  private var fixedGate: CompletableDeferred<Unit>? = null

  private val walk = SessionsWalk(
    fixed = {
      fixedWalks++
      fixedGate?.await()
      fixedComplete
    },
    mobile = {
      mobileWalks++
      true
    },
    auth = auth,
    clock = clock,
  )

  @Test
  fun `a walk runs both lists`() = runTest {
    walk.refreshIfStale()

    assertEquals(1, fixedWalks)
    assertEquals(1, mobileWalks)
  }

  @Test
  fun `an automatic trigger within 10 minutes of a complete walk does nothing`() = runTest {
    walk.refreshIfStale()
    later(9.minutes)

    walk.refreshIfStale()

    assertEquals(1, fixedWalks)
  }

  @Test
  fun `an automatic trigger 10 minutes after a complete walk walks again`() = runTest {
    walk.refreshIfStale()
    later(10.minutes)

    walk.refreshIfStale()

    assertEquals(2, fixedWalks)
  }

  @Test
  fun `an incomplete walk does not hold back the next trigger`() = runTest {
    fixedComplete = false
    walk.refreshIfStale()
    later(1.minutes)

    walk.refreshIfStale()

    assertEquals(2, mobileWalks)
  }

  @Test
  fun `pull to refresh walks whatever the throttle`() = runTest {
    walk.refreshIfStale()

    walk.refreshNow()

    assertEquals(2, fixedWalks)
  }

  @Test
  fun `a trigger while a walk runs waits for it instead of starting another`() = runTest {
    val gate = CompletableDeferred<Unit>().also { fixedGate = it }
    launch { walk.refreshNow() }
    runCurrent()
    launch { walk.refreshNow() }
    runCurrent()

    gate.complete(Unit)
    runCurrent()

    assertEquals(1, fixedWalks)
  }

  @Test
  fun `refreshing is true only while a walk runs`() = runTest {
    val gate = CompletableDeferred<Unit>().also { fixedGate = it }
    assertEquals(false, walk.refreshing.value)
    launch { walk.refreshNow() }
    runCurrent()
    assertEquals(true, walk.refreshing.value)

    gate.complete(Unit)
    runCurrent()

    assertEquals(false, walk.refreshing.value)
  }

  @Test
  fun `every sign in walks at once even right after the previous account walked`() = runTest {
    auth.start("token-a", PROFILE)
    val job = launch { walk.walkOnEverySignIn() }
    runCurrent()
    assertEquals(1, fixedWalks) // already signed in at launch

    auth.end()
    runCurrent()
    auth.start("token-b", PROFILE)
    runCurrent()

    assertEquals(2, fixedWalks)
    job.cancel()
  }

  @Test
  fun `a sign in that waits on the previous account pull to refresh still gets its own walk`() = runTest {
    auth.start("token-a", PROFILE)
    val job = launch { walk.walkOnEverySignIn() }
    runCurrent()
    val gate = CompletableDeferred<Unit>().also { fixedGate = it }
    launch { walk.refreshNow() } // account A pulls to refresh: still walking
    runCurrent()
    auth.end()
    auth.start("token-b", PROFILE)
    runCurrent()

    gate.complete(Unit)
    runCurrent()

    assertEquals(3, fixedWalks) // A at launch, A pulled, B signed in
    job.cancel()
  }

  private fun TestScope.later(by: Duration) {
    now += by
    runCurrent()
  }

  private companion object {
    val PROFILE = AccountProfile("u", "u@example.com")
  }
}
