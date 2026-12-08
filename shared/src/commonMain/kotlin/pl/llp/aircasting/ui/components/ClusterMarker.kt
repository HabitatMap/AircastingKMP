package pl.llp.aircasting.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * A cluster on the Explore map: a 40 % halo around a solid dot, larger than a station's halo so
 * clusters stand out. Explore's Android markers and the cluster callout both draw it, so the callout's
 * copy covers the tapped marker exactly; ExploreMap.ios.kt has a UIKit twin with the same sizes.
 */
@Composable
fun ClusterMarker(colour: Color, modifier: Modifier = Modifier) {
  Box(modifier.size(ClusterHaloSize).background(colour.copy(alpha = 0.4f), CircleShape), contentAlignment = Alignment.Center) {
    Box(Modifier.size(ClusterDotSize).background(colour, CircleShape))
  }
}

val ClusterHaloSize = 48.dp
private val ClusterDotSize = 24.dp
