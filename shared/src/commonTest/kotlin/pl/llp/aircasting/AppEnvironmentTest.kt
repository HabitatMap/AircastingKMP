package pl.llp.aircasting

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppEnvironmentTest {
  @Test
  fun `debug and qa use the experimental server`() {
    assertEquals("https://experimental.aircasting.org", AppEnvironment.of("debug").backendUrl)
    assertEquals("https://experimental.aircasting.org", AppEnvironment.of("qa").backendUrl)
  }

  @Test
  fun `release uses the production server`() {
    assertEquals("https://aircasting.org", AppEnvironment.of("release").backendUrl)
  }

  /** A misconfigured build must not quietly pick a server. */
  @Test
  fun `an unknown build name fails`() {
    assertFailsWith<IllegalStateException> { AppEnvironment.of("staging") }
    assertFailsWith<IllegalStateException> { AppEnvironment.of(null) }
  }
}
