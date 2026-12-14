package pl.llp.aircasting.i18n

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Guards every locale in [AppStrings] against blank or forgotten copy.
 *
 * Lives in `androidHostTest` rather than `commonTest` because enumerating an interface's
 * properties needs full reflection, which `commonMain`'s `kotlin.reflect` does not offer — the
 * JVM test target does. The alternative (hand-listing ~100 accessors) would rot instantly.
 */
class StringsCompletenessTest {
  /**
   * TODO(design): delete this set once the onboarding copy is written. The Figma frames still
   * carry lorem ipsum, which every locale shares deliberately — translating placeholder Latin
   * would only have to be undone. Removing these entries is what will force the translation.
   */
  private val onboardingPlaceholders = setOf(
    "onboardingMeasureTitle",
    "onboardingMeasureBody",
    "onboardingMapTitle",
    "onboardingMapBody",
    "onboardingShareTitle",
    "onboardingShareBody",
    "methodMobileTag"
  )

  /** Copy that is legitimately identical in every locale: symbols, brand and chemical names. */
  private val sharedAcrossLocales = setOf(
    "appLogo",
    "appSettingValueFahrenheit",
    "appSettingValueCelsius",
    "appSettingValueRegionUs",
    "appSettingValueMapSatellite",
    "appSettingsNotificationsHeader",
    "pollutantNo2",
    "pollutantOzone",
    "appSettingFahrenheit",
    "appSettingCelsius",
    "micDecibels",
    "thresholdMin", // "Min"/"Max" are the French labels too
    "thresholdMax",
    "pastSessionsMin", // "Min." / "Max." are French too
    "pastSessionsMax",
    "ok", // "OK" is the French button label too
    "customServerUrlLabel",
    "customServerPortLabel",
    "newSessionDeviceAirBeamHeader",
    "exploreFilterSource",
    "exploreOzone",
    "alertsDaily", // "24 h" / "1 h"
    "alertsHourly",
    "activeTagAirBeamMobile",
    "streamTemperature",
    "streamHumidity",
    "networkWifi",
    "notesTitle", // "Notes" is French too
    "pastSessionActions", // "Actions" is French too
  ) + onboardingPlaceholders

  /**
   * Only the plain `String` properties, read through the interface's `getX()` accessors; the
   * parameterised ones are functions taking arguments and can't be compared.
   */
  private fun textOf(strings: Strings): Map<String, String> =
    Strings::class.java.methods
      .filter { it.parameterCount == 0 && it.returnType == String::class.java && it.name.startsWith("get") }
      .associate { getter ->
        getter.name.removePrefix("get").replaceFirstChar { it.lowercase() } to getter.invoke(strings) as String
      }

  @Test
  fun `reflection actually sees the copy`() {
    assertTrue(textOf(EnStrings).size > 50, "Only found ${textOf(EnStrings).size} text fields")
  }

  @Test
  fun `no locale ships blank copy`() {
    AppStrings.forEach { (tag, strings) ->
      textOf(strings).forEach { (name, value) ->
        assertTrue(value.isNotBlank(), "$tag.$name is blank")
      }
    }
  }

  @Test
  fun `French copy is actually translated`() {
    val english = textOf(EnStrings)
    val untranslated = textOf(FrStrings)
      .filterKeys { it !in sharedAcrossLocales }
      .filter { (name, value) -> english[name] == value }
      .keys
    assertTrue(untranslated.isEmpty(), "Still English in FrStrings: $untranslated")
  }
}
