package pl.llp.aircasting.domain.session

import kotlinx.coroutines.flow.StateFlow

/** The authoritative session list walk (docs/SYNC.md §3), as the screens trigger it. */
interface SessionsRefresh {
  /** True while a walk runs: the pull-to-refresh indicator. */
  val refreshing: StateFlow<Boolean>

  /** A screen coming on screen: skipped right after a complete walk. */
  suspend fun refreshIfStale()

  /** Pull-to-refresh: walks whatever the throttle. */
  suspend fun refreshNow()
}
