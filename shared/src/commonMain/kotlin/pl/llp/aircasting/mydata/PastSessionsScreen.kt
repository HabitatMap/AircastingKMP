package pl.llp.aircasting.mydata

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import pl.llp.aircasting.i18n.LocalStrings
import pl.llp.aircasting.settings.SettingsScaffold

/** Figma 925:21111, big cards, with the card's ⋯ menu. Search, filters and the list/card toggle come later. */
@Composable
fun PastSessionsScreen(
  state: PastSessionsUiState,
  onBack: () -> Unit,
  onSelectStream: (uuid: String, sensorName: String) -> Unit,
  onSeeDetails: (uuid: String, sensorName: String?) -> Unit,
  onSeeFixedDetails: (uuid: String, sensorName: String?) -> Unit,
  onOpenActions: (uuid: String) -> Unit,
  menuActions: PastSessionMenuActions,
  /** Pull-to-refresh: walks the whole session lists (docs/SYNC.md §3). */
  onRefresh: () -> Unit,
) {
  SettingsScaffold(title = LocalStrings.current.pastSessionsTitle, onBack = onBack) { padding ->
    val direction = LocalLayoutDirection.current
    // Below the top bar, so the indicator slides out from under it rather than behind it.
    PullToRefreshBox(
      isRefreshing = state.refreshing,
      onRefresh = onRefresh,
      modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
    ) {
    LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
        start = padding.calculateStartPadding(direction) + 24.dp,
        end = padding.calculateEndPadding(direction) + 24.dp,
        top = 8.dp,
        bottom = padding.calculateBottomPadding() + 48.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
      items(state.sessions, key = { it.uuid }) { card ->
        PastSessionCardView(
          card,
          summaryOnly = false,
          onSelectStream = { onSelectStream(card.uuid, it) },
          onSeeDetails = { (if (card.isFixed) onSeeFixedDetails else onSeeDetails)(card.uuid, card.selected?.sensorName) },
          onOpenActions = { onOpenActions(card.uuid) },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
    }
  }
  PastSessionMenuHost(state.menu, menuActions)
}
