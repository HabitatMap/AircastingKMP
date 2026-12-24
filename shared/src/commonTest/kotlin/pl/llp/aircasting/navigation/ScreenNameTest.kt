package pl.llp.aircasting.navigation

import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenNameTest {
  @Test
  fun `drops the package`() {
    assertEquals("ShellRoute", screenName("pl.llp.aircasting.navigation.ShellRoute"))
  }

  @Test
  fun `keeps the enclosing route of a nested one`() {
    assertEquals("SettingsRoute.Root", screenName("pl.llp.aircasting.navigation.SettingsRoute.Root"))
  }

  @Test
  fun `leaves out path and query arguments`() {
    assertEquals(
      "SessionDetailsRoute",
      screenName("pl.llp.aircasting.navigation.SessionDetailsRoute/{uuid}/{sensorName}"),
    )
    assertEquals("NewSessionRoute", screenName("pl.llp.aircasting.navigation.NewSessionRoute?method={method}"))
  }

  @Test
  fun `names a destination without a route`() {
    assertEquals("unknown", screenName(null))
  }
}
