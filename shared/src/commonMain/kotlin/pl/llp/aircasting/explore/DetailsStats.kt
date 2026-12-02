package pl.llp.aircasting.explore

import pl.llp.aircasting.domain.StationDetails
import pl.llp.aircasting.domain.StationStream
import pl.llp.aircasting.i18n.Strings
import pl.llp.aircasting.ui.chart.WindowStats
import pl.llp.aircasting.ui.format.DateFormatter

/** One stat column on the details screen. */
internal data class DetailsStat(val label: String, val value: Int?)

/**
 * - Explore station: NOW · MIN. 24H · MAX. 24H, the server's last 24 h. [window] is ignored.
 * - Our own live session, mobile or fixed: NOW · AVG. · MIN. · MAX. (Figma 859:7216).
 * - Our own finished session: AVG. · MIN. · MAX.: nothing is "now" any more.
 *
 * Our own sessions' AVG. · MIN. · MAX. cover the readings the graph or the track map has in view
 * ([window]), not the whole session (*decided 2026-12-02*); null = none in view, shown as dashes.
 */
internal fun StationDetails.stats(stream: StationStream, strings: Strings, window: WindowStats?): List<DetailsStat> {
  val now = DetailsStat(strings.stationNow, stream.value)
  if (startTime == null) {
    return listOf(now, DetailsStat(strings.stationMin24h, stream.min), DetailsStat(strings.stationMax24h, stream.max))
  }
  val visible = listOf(
    DetailsStat(strings.pastSessionsAvg.uppercase(), window?.avg),
    DetailsStat(strings.pastSessionsMin.uppercase(), window?.min),
    DetailsStat(strings.pastSessionsMax.uppercase(), window?.max),
  )
  return if (endTime == null) listOf(now) + visible else visible
}

/**
 * Own sessions' line under the title (Figma 1138:28732, the "Location name" slot): start - newest
 * measurement, live or finished (*decided 2026-11-24*; legacy `DurationStringHelper` showed the
 * start alone while live and used the finish tap as the end). The start alone until the first
 * measurement. Null for Explore stations.
 */
internal fun StationDetails.timeRange(dates: DateFormatter): String? {
  val start = startTime ?: return null
  return dates.range(start, streams.mapNotNull { it.measuredAt }.maxOrNull(), timeZone)
}
