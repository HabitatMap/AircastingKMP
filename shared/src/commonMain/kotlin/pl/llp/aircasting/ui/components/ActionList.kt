package pl.llp.aircasting.ui.components

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_arrow_forward_ios
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/** The rounded white list inside a card's Actions sheet (Figma 1014:31165). */
@Composable
fun ActionGroup(content: @Composable ColumnScope.() -> Unit) {
  Column(
    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 48.dp)
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceContainerLowest)
      .padding(vertical = 8.dp),
    content = content,
  )
}

/** One row of an [ActionGroup]. [onClick] null = disabled, greyed out; [supporting] says why. */
@Composable
fun ActionRow(
  icon: DrawableResource,
  label: String,
  color: Color,
  onClick: (() -> Unit)?,
  supporting: String? = null,
  chevron: Boolean = false,
) {
  val tint = if (onClick == null) MaterialTheme.colorScheme.outline else color
  Row(
    Modifier.fillMaxWidth()
      .heightIn(min = 52.dp)
      .clickable(enabled = onClick != null, onClick = { onClick?.invoke() })
      .padding(horizontal = 20.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp), tint = tint)
    Column(Modifier.weight(1f)) {
      Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
      supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline) }
    }
    if (chevron) Icon(painterResource(Res.drawable.ic_arrow_forward_ios), null, Modifier.size(16.dp), tint = tint)
  }
}
