package pl.llp.aircasting.alerts

/**
 * How often the server may email about one alert. Legacy offers only these two
 * (`ThresholdAlertFrequency`); the server stores hours and accepts only 1 or 24.
 */
enum class AlertFrequency(val hours: Int) {
  Hourly(1),
  Daily(24);

  companion object {
    /** Legacy `ThresholdAlertFrequency.build`: anything but 1 reads as daily. */
    fun fromHours(hours: Int): AlertFrequency = if (hours == Hourly.hours) Hourly else Daily
  }
}

/** Email when a reading passes [threshold], at most once per [frequency]. */
data class AlertSetting(val threshold: Double, val frequency: AlertFrequency)

enum class AlertDirection { Below, Above }

/**
 * The user's alerts on one stream, as the server has them: email when it goes [above] or drops [below] a
 * value. Null = no alert that way. The server requires below < above when both are set.
 */
data class StreamAlerts(val sensorName: String, val above: AlertSetting?, val below: AlertSetting?)
