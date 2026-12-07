package pl.llp.aircasting.navigation

import aircasting.shared.generated.resources.Res
import aircasting.shared.generated.resources.ic_add_circle
import aircasting.shared.generated.resources.ic_add_circle_filled
import aircasting.shared.generated.resources.ic_folder
import aircasting.shared.generated.resources.ic_folder_filled
import aircasting.shared.generated.resources.ic_home
import aircasting.shared.generated.resources.ic_home_filled
import aircasting.shared.generated.resources.ic_map
import aircasting.shared.generated.resources.ic_map_filled
import aircasting.shared.generated.resources.ic_sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

@Composable
fun AircastingNavBar(selected: AppTab, onSelect: (AppTab) -> Unit, modifier: Modifier = Modifier) {
  val strings = LocalStrings.current
  NavigationBar(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    tonalElevation = 0.dp,
    modifier = modifier.shadow(elevation = 3.dp),
  ) {
    AppTab.entries.forEach { tab ->
      val isSelected = tab == selected
      NavigationBarItem(
        selected = isSelected,
        onClick = { onSelect(tab) },
        icon = {
          Icon(painterResource(tab.icon(isSelected)), contentDescription = null)
        },
        label = { Text(strings.label(tab), style = MaterialTheme.typography.labelMedium) },
        colors = NavigationBarItemDefaults.colors(
          selectedIconColor = MaterialTheme.colorScheme.primaryContainer,
          selectedTextColor = MaterialTheme.colorScheme.onSurface,
          // Figma "tinted chip container" #EBF8FE = primaryContainer at 8 percent over white.
          indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.08f),
          unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
          unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
      )
    }
  }
}

private fun AppTab.icon(selected: Boolean): DrawableResource = when (this) {
  AppTab.Home -> if (selected) Res.drawable.ic_home_filled else Res.drawable.ic_home
  AppTab.Explore -> if (selected) Res.drawable.ic_map_filled else Res.drawable.ic_map
  AppTab.Record -> if (selected) Res.drawable.ic_add_circle_filled else Res.drawable.ic_add_circle
  AppTab.Active -> Res.drawable.ic_sensors // Material Symbols has no filled "sensors"
  AppTab.MyData -> if (selected) Res.drawable.ic_folder_filled else Res.drawable.ic_folder
}
