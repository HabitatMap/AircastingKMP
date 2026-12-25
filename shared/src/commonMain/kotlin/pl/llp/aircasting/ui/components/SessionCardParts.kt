package pl.llp.aircasting.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import pl.llp.aircasting.ui.theme.LocalBrandColors

/** Figma "UserTag": hairline-outlined pill. */
@Composable
fun UserTag(tag: String, modifier: Modifier = Modifier) {
  Text(
    tag,
    modifier.border(0.65.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
      .padding(horizontal = 8.dp, vertical = 2.dp),
    style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

/**
 * A card's user tags on one line that scrolls sideways. It always takes one tag's height, even with
 * no tags, so every session card in a list is the same height.
 */
@Composable
fun UserTagRow(tags: List<String>) {
  Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    if (tags.isEmpty()) {
      // Holds the row open to exactly one tag's height, font scale included; invisible and silent.
      UserTag("", Modifier.alpha(0f).clearAndSetSemantics {})
    } else {
      tags.forEach { UserTag(it) }
    }
  }
}

/** Section count next to a title: grey when 0, primary-tinted otherwise. */
@Composable
fun CountBadge(count: Int) {
  val empty = count == 0
  Text(
    count.toString(),
    Modifier.clip(CircleShape)
      .background(
        if (empty) MaterialTheme.colorScheme.surfaceContainerHigh
        else LocalBrandColors.current.tint.copy(alpha = 0.08f),
      )
      .padding(horizontal = 8.dp, vertical = 2.dp),
    style = MaterialTheme.typography.labelLargeEmphasized,
    color = if (empty) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimaryContainer,
  )
}

/** Figma "Button - outline" on session cards. */
@Composable
fun CardButton(
  label: String,
  onClick: () -> Unit,
  borderColor: Color,
  contentColor: Color,
  modifier: Modifier = Modifier,
  icon: DrawableResource? = null,
  enabled: Boolean = true,
) {
  OutlinedButton(
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.2.dp, if (enabled) borderColor else borderColor.copy(alpha = 0.38f)),
    colors = ButtonDefaults.outlinedButtonColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
      contentColor = contentColor,
    ),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
  ) {
    icon?.let {
      Icon(painterResource(it), contentDescription = null, Modifier.size(16.dp))
      Spacer(Modifier.width(6.dp))
    }
    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
  }
}
