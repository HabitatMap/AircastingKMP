package pl.llp.aircasting.alerts

import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.ui.streamChipLabel

/**
 * A stream card's title on the alerts screen (Figma 2218:2643): the parameter's full name, as Explore's
 * filter names them, except particulate matter, which keeps its size (`PM 2.5`) — there are several.
 */
internal fun alertStreamLabel(sensorName: String, strings: Strings): String =
  when (sensorName.substringAfter('-')) {
    "F", "C" -> strings.exploreTemperature
    "RH" -> strings.exploreHumidity
    "O3" -> strings.exploreOzone
    "NO2" -> strings.exploreNitrogenDioxide
    else -> streamChipLabel(sensorName)
  }
