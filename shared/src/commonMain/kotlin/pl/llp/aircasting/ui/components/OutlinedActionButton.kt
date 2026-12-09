package pl.llp.aircasting.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.ui.theme.AircastingTheme

/** Figma "Button - outline": white fill, 1.2dp primary border, label in on-primary-container, 16dp corners. */
@Composable
fun OutlinedActionButton(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
  borderColor: Color = MaterialTheme.colorScheme.primary,
  enabled: Boolean = true,
) {
  OutlinedButton(
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.2.dp, borderColor),
    colors = ButtonDefaults.outlinedButtonColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
      contentColor = contentColor,
    ),
    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
  ) {
    Text(label, style = MaterialTheme.typography.titleMedium)
  }
}

@Preview
@Composable
fun OutlinedActionButtonPreview() {
  AircastingTheme(content = {
    Column {
      OutlinedActionButton(label = "Label", onClick = {})
    }
  })
}