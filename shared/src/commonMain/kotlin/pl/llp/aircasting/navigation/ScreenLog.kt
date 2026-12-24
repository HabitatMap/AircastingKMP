package pl.llp.aircasting.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import co.touchlab.kermit.Logger

private val log = Logger.withTag("Screens")

/**
 * Logs where the user is, so the log file shows what led up to a report: the app going to the
 * foreground or background, each screen and each tab. Screen names only, never their arguments.
 */
@Composable
internal fun LogScreens(nav: NavController, tab: AppTab) {
  LifecycleEventEffect(Lifecycle.Event.ON_START) { log.i { "foreground" } }
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) { log.i { "background" } }
  LaunchedEffect(nav) {
    nav.currentBackStackEntryFlow.collect { log.i { "screen ${screenName(it.destination.route)}" } }
  }
  LaunchedEffect(tab) { log.i { "tab $tab" } }
}

/**
 * A type-safe route is the class's qualified name, then its arguments as `/{uuid}` or `?method={method}`.
 * Keeps the class name, with its enclosing route if nested (`SettingsRoute.Root`).
 */
internal fun screenName(route: String?): String =
  route?.substringBefore('/')?.substringBefore('?')
    ?.split('.')?.dropWhile { it.firstOrNull()?.isLowerCase() == true }?.joinToString(".")
    ?: "unknown"
