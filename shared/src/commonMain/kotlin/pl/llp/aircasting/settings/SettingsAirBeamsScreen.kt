package pl.llp.aircasting.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.navigation.SettingsRoute
import pl.llp.aircasting.navigation.title

/** Settings → AirBeam management. For now one row: the storage sync wizard. */
@Composable
fun SettingsAirBeamsScreen(onBack: () -> Unit, onSyncStorage: () -> Unit) {
  val strings = LocalStrings.current
  SettingsScaffold(title = strings.title(SettingsRoute.AirBeams), onBack = onBack) { padding ->
    Column(Modifier.padding(padding).padding(horizontal = 24.dp)) {
      SettingsSection(header = null) {
        SettingsLinkRow(
          title = strings.settingsSyncStorageTitle,
          subtitle = strings.settingsSyncStorageSubtitle,
          subtitleMaxLines = Int.MAX_VALUE,
          onClick = onSyncStorage,
        )
      }
    }
  }
}
