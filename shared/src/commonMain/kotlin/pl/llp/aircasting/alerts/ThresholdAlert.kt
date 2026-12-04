package pl.llp.aircasting.alerts

/**
 * How often the server may email about one stream. Legacy offers only these two
 * (`ThresholdAlertFrequency`); the server stores hours.
 */
enum class AlertFrequency(val hours: Int) {
  Hourly(1),
  Daily(24);

  companion object {
    /** Legacy `ThresholdAlertFrequency.build`: anything but 1 reads as daily. */
    fun fromHours(hours: Int): AlertFrequency = if (hours == Hourly.hours) Hourly else Daily
  }
}

/** What the user wants for one stream: email when it goes above [threshold]. */
data class AlertSetting(val threshold: Double, val frequency: AlertFrequency)

/** An alert the server has, on one of a session's streams. */
data class ThresholdAlert(
  val id: Long,
  val sensorName: String,
  val threshold: Double,
  val frequency: AlertFrequency,
) {
  val setting: AlertSetting get() = AlertSetting(threshold, frequency)
}

sealed interface AlertChange {
  data class Delete(val id: Long) : AlertChange
  data class Create(val sensorName: String, val setting: AlertSetting) : AlertChange
}

/**
 * The requests that turn a session's [current] alerts into [wanted] (sensor name → setting, null = off).
 * A sensor not in [wanted] is left alone.
 *
 * The server has no update and allows one alert per user and stream, so an edit is delete + create, and
 * every delete goes first: a create for a stream that still has its old alert would be refused.
 */
fun alertChanges(current: List<ThresholdAlert>, wanted: Map<String, AlertSetting?>): List<AlertChange> {
  val deletes = mutableListOf<AlertChange.Delete>()
  val creates = mutableListOf<AlertChange.Create>()
  wanted.forEach { (sensor, setting) ->
    val existing = current.find { it.sensorName == sensor }
    if (existing?.setting == setting) return@forEach
    existing?.let { deletes += AlertChange.Delete(it.id) }
    setting?.let { creates += AlertChange.Create(sensor, it) }
  }
  return deletes + creates
}
