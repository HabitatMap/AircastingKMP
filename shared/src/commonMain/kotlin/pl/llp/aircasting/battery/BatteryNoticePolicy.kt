package pl.llp.aircasting.battery

/**
 * What the battery notification should say. [alert]: this time loudly, on the alert channel.
 * [announce]: this time popping up without sound, so the user learns the notification is there.
 */
data class BatteryNotice(val percent: Int, val isLow: Boolean, val alert: Boolean, val announce: Boolean = false)

/**
 * Legacy `BatteryLevelService`'s rules, as a pure function of the levels seen so far:
 * - redraw only when the level leaves the band 3 below to 2 above the last shown one, so a
 *   reading that wobbles by a percent doesn't redraw the notification every measurement;
 * - 15 % or less reads "Battery low"; the first such level alerts, and only a level above 20 %
 *   arms the alert again, so a battery hovering around 15 % doesn't alert over and over.
 *
 * One instance per link: legacy restarted the service, and so these rules, after a reconnect.
 * Unlike legacy, the very first level is always shown (legacy compared it to 0 and skipped 0–2 %).
 */
class BatteryNoticePolicy {
  private var shown: Int? = null
  private var alerted = false

  /** The notice to show for [percent], or `null` to leave the current one as it is. */
  fun next(percent: Int): BatteryNotice? {
    val last = shown
    if (last != null && percent in (last - 3)..(last + 2)) return null
    shown = percent

    val isLow = percent <= LowLevel
    val alert = isLow && !alerted
    if (alert) alerted = true
    if (percent > RearmLevel) alerted = false
    return BatteryNotice(percent, isLow, alert)
  }

  private companion object {
    const val LowLevel = 15
    const val RearmLevel = 20
  }
}
