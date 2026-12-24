package pl.llp.aircasting.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import co.touchlab.kermit.Logger
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import pl.llp.aircasting.auth.AuthGate
import pl.llp.aircasting.auth.AuthRepository
import pl.llp.aircasting.data.auth.isSignedIn
import pl.llp.aircasting.onboarding.OnboardingRepository
import pl.llp.aircasting.settings.SettingsAirBeamsScreen
import pl.llp.aircasting.settings.SettingsRootScreen
import pl.llp.aircasting.settings.account.SettingsAccountScreen

@Serializable
data object ShellRoute

@Composable
fun AppNavHost(onRequestLocation: () -> Unit = {}) {
  val nav = rememberNavController()
  val auth = koinInject<AuthRepository>()
  val onboarding = koinInject<OnboardingRepository>()
  val session by auth.state.collectAsStateWithLifecycle()
  val onboarded by onboarding.completed.collectAsStateWithLifecycle()

  val entry = appEntry(onboarded = onboarded, signedIn = session.isSignedIn)
  val startEntry = remember { entry }
  var shownEntry by remember { mutableStateOf(startEntry) }
  LaunchedEffect(entry) {
    if (entry == shownEntry) return@LaunchedEffect
    shownEntry = entry
    nav.navigate(entry.route) { popUpTo(0) { inclusive = true } }
  }
  // Hoisted out of the shell so a started session can land the user on Active.
  var tab by rememberSaveable { mutableStateOf(AppTab.Home) }
  LogScreens(nav, tab)
  NavHost(
    navController = nav,
    startDestination = startEntry.route,
    enterTransition = enterTransition,
    exitTransition = exitTransition,
    popEnterTransition = popEnterTransition,
    popExitTransition = popExitTransition,
  ) {
    composable<ShellRoute> {
      ShellScreen(
        selected = tab,
        onSelect = { tab = it },
        onRequestLocation = onRequestLocation,
        onOpenSettings = { nav.navigateOnce(SettingsRoute.Root) },
        onStartNewSession = { method -> nav.navigateOnce(NewSessionRoute(method?.name)) },
        onRecoverData = { nav.navigateOnce(StorageSyncRoute()) },
        onFinishAndSync = { uuid -> nav.navigateOnce(StorageSyncRoute(finishing = uuid)) },
        onOpenStation = { uuid -> nav.navigateOnce(StationDetailsRoute(uuid)) },
        onOpenSession = { uuid, sensorName -> nav.navigateOnce(SessionDetailsRoute(uuid, sensorName)) },
        onOpenFixedSession = { uuid, sensorName -> nav.navigateOnce(FixedSessionDetailsRoute(uuid, sensorName)) },
        onOpenPastSessions = { nav.navigateOnce(PastSessionsRoute) },
        onOpenAlerts = { uuid -> nav.navigateOnce(ThresholdAlertsRoute(uuid, own = true)) },
      )
    }
    composable<PastSessionsRoute> {
      PastSessionsDestination(
        onBack = { nav.popBackStack() },
        onOpenSession = { uuid, sensorName -> nav.navigateOnce(SessionDetailsRoute(uuid, sensorName)) },
        onOpenFixedSession = { uuid, sensorName -> nav.navigateOnce(FixedSessionDetailsRoute(uuid, sensorName)) },
      )
    }
    composable<StationDetailsRoute> { entry ->
      val uuid = entry.toRoute<StationDetailsRoute>().uuid
      StationDetailsDestination(
        uuid,
        onBack = { nav.popBackStack() },
        onOpenAlerts = { nav.navigateOnce(ThresholdAlertsRoute(uuid, own = false)) },
      )
    }
    composable<SessionDetailsRoute> { entry ->
      SessionDetailsDestination(entry.toRoute(), onBack = { nav.popBackStack() })
    }
    composable<FixedSessionDetailsRoute> { entry ->
      val route = entry.toRoute<FixedSessionDetailsRoute>()
      FixedSessionDetailsDestination(
        route,
        onBack = { nav.popBackStack() },
        onOpenAlerts = { nav.navigateOnce(ThresholdAlertsRoute(route.uuid, own = true)) },
      )
    }
    composable<ThresholdAlertsRoute> { entry ->
      ThresholdAlertsDestination(entry.toRoute(), onBack = { nav.popBackStack() })
    }
    composable<NewSessionRoute> { entry ->
      NewSessionDestination(
        route = entry.toRoute(),
        onExit = dropUnlessResumed { nav.popBackStack() },
        onStarted = {
          tab = AppTab.Active
          nav.popBackStack()
        },
      )
    }
    composable<StorageSyncRoute> { entry ->
      StorageSyncDestination(
        entry.toRoute<StorageSyncRoute>().finishing,
        onExit = dropUnlessResumed { nav.popBackStack() },
      )
    }
    composable<OnboardingRoute> { OnboardingDestination() }
    composable<AuthRoute> {
      AuthDestination(onForgotPassword = { nav.navigateOnce(ForgotPasswordRoute) })
    }
    composable<ForgotPasswordRoute> { ForgotPasswordDestination(onBack = { nav.popBackStack() }) }

    settingsGraph(nav)
  }
}
private val AppEntry.route: Any
  get() = when (this) {
    AppEntry.Onboarding -> OnboardingRoute
    AppEntry.Auth -> AuthRoute
    AppEntry.Shell -> ShellRoute
  }

private fun NavGraphBuilder.settingsGraph(nav: NavHostController) {
  val pop: () -> Unit = { nav.popBackStack() }

  composable<SettingsRoute.Root> {
    SettingsRootScreen(onBack = pop, onSection = { nav.navigateOnce(it) })
  }
  composable<SettingsRoute.Account> {
    AuthGate(
      onCancelled = pop,
      onForgotPassword = { nav.navigateOnce(ForgotPasswordRoute) },
    ) {
      AccountRoute(onBack = pop)
    }
  }

  composable<SettingsRoute.AirBeams> {
    SettingsAirBeamsScreen(onBack = pop, onSyncStorage = { nav.navigateOnce(StorageSyncRoute()) })
  }
  composable<SettingsRoute.Help> { HelpRoute(onBack = pop) }
  composable<SettingsRoute.AppSettings> {
    AppSettingsRoute(
      onBack = pop,
      onOpenCustomServer = { nav.navigateOnce(SettingsRoute.CustomDataServer) })
  }
  composable<SettingsRoute.CustomDataServer> { CustomDataServerRoute(onExit = pop) }

}

private fun NavController.navigateOnce(route: Any) {
  if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) navigate(route)
}

private const val NavDurationMs = 300

private val NavSpec: FiniteAnimationSpec<IntOffset> =
  tween(durationMillis = NavDurationMs, easing = FastOutSlowInEasing)

val enterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
  slideInHorizontally(initialOffsetX = { it }, animationSpec = NavSpec)
}

val exitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
  slideOutHorizontally(targetOffsetX = { -it / 3 }, animationSpec = NavSpec)
}
val popEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
  slideInHorizontally(initialOffsetX = { -it / 3 }, animationSpec = NavSpec)
}

val popExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
  slideOutHorizontally(targetOffsetX = { it }, animationSpec = NavSpec)
}
