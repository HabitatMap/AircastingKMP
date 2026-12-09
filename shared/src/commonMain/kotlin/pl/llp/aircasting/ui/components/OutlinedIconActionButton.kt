package pl.llp.aircasting.ui.components

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_add_notes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import pl.llp.aircasting.ui.theme.AircastingTheme

@Composable
fun OutlinedIconActionButton(
  label: String,
  res: DrawableResource,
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
    Icon(
      painterResource(res),
      contentDescription = null,
      Modifier.size(ButtonDefaults.IconSize)
    )
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(label, style = MaterialTheme.typography.titleMedium)
  }
}

@Preview
@Composable
fun OutlinedIconActionButtonPreview() {
  AircastingTheme(content = {
    Column {
      OutlinedIconActionButton(res = Res.drawable.ic_add_notes, label = "Label", onClick = {})
    }
  })
}