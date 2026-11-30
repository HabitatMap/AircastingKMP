package pl.llp.aircasting.domain.session

import io.ktor.http.encodeURLParameter

/**
 * The server's session link opened on one stream: it opens only with `sensor_name` (`API_V3.md`; legacy
 * `ShareHelper` appends it the same way). Null until the server has the session, or with no stream.
 */
fun sessionShareLink(shareUrl: String?, sensorName: String?): String? =
  if (shareUrl == null || sensorName == null) null else "$shareUrl?sensor_name=${sensorName.encodeURLParameter()}"
