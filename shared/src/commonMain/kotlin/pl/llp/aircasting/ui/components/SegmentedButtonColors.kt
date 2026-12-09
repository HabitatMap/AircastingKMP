package pl.llp.aircasting.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Figma "Segmented button", as on the station chart (1379:23328 dark, Active page light): label and
 * check in secondary, unselected segments outlined in primary, the selected one outlined in
 * secondary and filled with secondary at 16 percent so it stands out in dark theme too.
 */
@Composable
fun aircastingSegmentedButtonColors(): SegmentedButtonColors {
  val colors = MaterialTheme.colorScheme
  return SegmentedButtonDefaults.colors(
    activeContainerColor = colors.secondary.copy(alpha = 0.16f),
    activeContentColor = colors.secondary,
    activeBorderColor = colors.secondary,
    inactiveContainerColor = Color.Transparent,
    inactiveContentColor = colors.secondary,
    inactiveBorderColor = colors.primary,
  )
}
