package pl.llp.aircasting.i18n

import androidx.compose.ui.text.intl.Locale
import cafe.adriel.lyricist.LanguageTag
import pl.llp.aircasting.settings.app.resolveLanguage

/**
 * The copy outside composition (notifications), picked the way [pl.llp.aircasting.App] picks it:
 * the language chosen in the app's settings, else the system's.
 */
fun stringsFor(chosen: LanguageTag?): Strings =
  AppStrings.getValue(resolveLanguage(chosen, Locale.current.toLanguageTag(), AppStrings.keys))
