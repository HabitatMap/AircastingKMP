package pl.llp.aircasting.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Figma "Segmented button" (328:15841): primary border on every segment, label and check in
 * secondary, the selected segment tinted primaryContainer at 8 percent.
 */
@Composable
fun aircastingSegmentedButtonColors(): SegmentedButtonColors {
  val colors = MaterialTheme.colorScheme
  return SegmentedButtonDefaults.colors(
    activeContainerColor = colors.primaryContainer.copy(alpha = 0.08f),
    activeContentColor = colors.secondary,
    activeBorderColor = colors.primary,
    inactiveContainerColor = Color.Transparent,
    inactiveContentColor = colors.secondary,
    inactiveBorderColor = colors.primary,
  )
}
