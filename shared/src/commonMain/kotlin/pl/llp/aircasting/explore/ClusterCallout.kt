package pl.llp.aircasting.explore

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_zoom_in
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.map.MapCamera
import pl.llp.aircasting.map.WebMercator
import pl.llp.aircasting.map.pinnedAt
import pl.llp.aircasting.ui.components.ClusterHaloSize
import pl.llp.aircasting.ui.components.ClusterMarker
import pl.llp.aircasting.ui.theme.LocalAqColors
import pl.llp.aircasting.ui.theme.LocalBrandColors

/**
 * The first tap on a cluster (web map's cluster popup). The cluster's own marker becomes the
 * callout's first element and stays exactly on the cluster, so it's clear which cluster this is:
 *
 *   ( ◉  3 stations          (⊕) )
 *   (    13 µg/m³ avg            )
 *
 * Text and colours as the session map's reading tooltip. Tapping the callout closes it; ⊕ zooms in.
 * [unit] null = no single type selected; the server sends no average then, so only the count shows.
 */
@Composable
fun ClusterCallout(
  cluster: ExploreMarker.Dot, unit: String?, camera: () -> MapCamera,
  onZoomIn: () -> Unit, onClose: () -> Unit,
) {
  val strings = LocalStrings.current
  val colours = MaterialTheme.colorScheme
  val muted = colours.onSurfaceVariant
  // A pill, so the left end is concentric with the marker's halo.
  Surface(
    Modifier.pinnedAt(
      WebMercator.x(cluster.location.longitude), WebMercator.y(cluster.location.latitude), camera,
      anchorX = Padding + ClusterHaloSize / 2,
    ),
    shape = RoundedCornerShape(50),
    color = colours.background,
    shadowElevation = 1.dp,
  ) {
    // clickable inside the Surface: outside, its clip would cut off the shadow.
    Row(
      Modifier.clickable(onClickLabel = strings.mapTooltipClose, onClick = onClose).padding(Padding),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ClusterMarker(cluster.level?.let(LocalAqColors.current::forLevel) ?: LocalBrandColors.current.accent)
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(strings.exploreClusterStations(cluster.count), style = MaterialTheme.typography.labelSmall, color = muted)
        cluster.value?.let { value ->
          Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              value.toString(),
              Modifier.alignByBaseline(),
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
              color = colours.onBackground,
            )
            Text(
              listOfNotNull(unit, strings.exploreClusterAverage).joinToString(" "),
              Modifier.alignByBaseline(),
              style = MaterialTheme.typography.labelSmall,
              color = muted,
            )
          }
        }
      }
      // Primary outlined button colours (OutlinedActionButton), at the marker's size, halo included,
      // so the two ends of the pill are equal.
      OutlinedIconButton(
        onClick = onZoomIn,
        modifier = Modifier.padding(start = 4.dp).size(ClusterHaloSize),
        border = BorderStroke(1.2.dp, colours.primary),
        colors = IconButtonDefaults.outlinedIconButtonColors(
          containerColor = colours.surfaceContainerLowest,
          contentColor = colours.onPrimaryContainer,
        ),
      ) {
        Icon(painterResource(Res.drawable.ic_zoom_in), contentDescription = strings.exploreZoomIn)
      }
    }
  }
}

private val Padding = 4.dp
