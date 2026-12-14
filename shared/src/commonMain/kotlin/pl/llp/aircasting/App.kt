package pl.llp.aircasting

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.lyricist.ProvideStrings
import cafe.adriel.lyricist.rememberStrings
import org.koin.compose.koinInject
import pl.llp.aircasting.i18n.AppStrings
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.navigation.AppNavHost
import pl.llp.aircasting.settings.app.AppSettingsRepository
import pl.llp.aircasting.ui.SplashGate
import pl.llp.aircasting.ui.clearFocusOnTap
import pl.llp.aircasting.ui.format.DateFormatter
import pl.llp.aircasting.ui.format.LocalDateFormatter
import pl.llp.aircasting.ui.theme.AircastingTheme

@Composable
@Preview
fun App(onRequestLocation: () -> Unit = {}) {
  val preferences by koinInject<AppSettingsRepository>().preferences.collectAsStateWithLifecycle()
  val lyricist = rememberStrings(
    AppStrings,
    currentLanguageTag = preferences.language ?: Locale.current.toLanguageTag(),
  )
  ProvideStrings(lyricist, LocalStrings) {
    val dateFormatter = remember(preferences.regionalFormat) { DateFormatter(preferences.regionalFormat) }
    CompositionLocalProvider(LocalDateFormatter provides dateFormatter) {
      AircastingTheme(darkTheme = preferences.isDarkMode ?: isSystemInDarkTheme()) {
        SplashGate {
          // Tapping outside a field closes the keyboard on every screen.
          Box(Modifier.fillMaxSize().clearFocusOnTap()) { AppNavHost(onRequestLocation) }
        }
      }
    }
  }
}
