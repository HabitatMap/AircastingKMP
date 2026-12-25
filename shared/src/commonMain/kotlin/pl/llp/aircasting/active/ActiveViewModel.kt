package pl.llp.aircasting.active

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.llp.aircasting.domain.ThresholdsRepository
import pl.llp.aircasting.domain.session.SessionsRefresh
import pl.llp.aircasting.recording.PhoneMicDeviceId
import pl.llp.aircasting.recording.FinishingSession
import pl.llp.aircasting.recording.storage.SyncState
import kotlin.time.Clock

data class ActiveUiState(
  val mobile: List<ActiveSessionCard> = emptyList(),
  /** Mirrored from the backend into the DB (`FixedSessionsSync`); the backend is their source of truth. */
  val fixed: List<ActiveSessionCard> = emptyList(),
  /** Phone-mic sessions: also MOBILE rows, told apart by [PhoneMicDeviceId]. */
  val microphone: List<ActiveSessionCard> = emptyList(),
  val confirmingFinish: ActiveSessionCard? = null,
  /** The card whose ⋯ Actions sheet is open. */
  val actions: ActiveSessionCard? = null,
  /** Uuid of the mobile / phone-mic session whose Add note sheet is open. */
  val addingNote: String? = null,
  /** A list walk is running: the pull-to-refresh indicator. */
  val refreshing: Boolean = false,
  /** Sections the user folded; stored, so they stay folded after a restart. */
  val collapsed: Set<ActiveSection> = emptySet(),
  /** What the dialog of a finish that syncs first shows; null = no dialog. */
  val finishSync: SyncState? = null,
)

/** The overlays and the indicator, as one combine source: combine's typed overloads stop at five flows. */
private data class Overlays(val confirming: String?, val actions: String?, val note: String?, val refreshing: Boolean)

class ActiveViewModel(
  sessions: ActiveSessionsRepository,
  private val fixedSessions: ActiveFixedSessionsRepository,
  thresholds: ThresholdsRepository,
  private val sections: StoredActiveSections,
  /** Judges "Offline" on each emission; the fixed list re-emits every poll, so it stays current. */
  private val clock: Clock,
  private val refresher: SessionsRefresh,
  private val finish: suspend (uuid: String) -> Unit,
  /** Takes a session off the link and leaves it open: see [releaseForSync]. */
  private val release: suspend (uuid: String) -> Unit,
  /** `SessionFinisher`: the session a Mini V2 is still handing over, and its dialog's two ways out. */
  finishing: StateFlow<FinishingSession>,
  private val discard: suspend () -> Unit,
  private val closeSync: () -> Unit,
) : ViewModel() {
  /** Chosen chip per session uuid. Kept in memory only; legacy also persists it (SelectedStreams). */
  private val selectedSensors = MutableStateFlow(emptyMap<String, String>())
  private val confirming = MutableStateFlow<String?>(null)
  private val actionsFor = MutableStateFlow<String?>(null)
  private val noteFor = MutableStateFlow<String?>(null)

  val state: StateFlow<ActiveUiState> = combine(
    sessions.observeMobile(),
    // Starts empty: combine waits for every source's first value, and mobile cards must not wait on
    // the fixed source (a fake or a slow first DB read).
    fixedSessions.observeFixed().onStart { emit(emptyList()) },
    thresholds.observe(),
    selectedSensors,
    combine(confirming, actionsFor, noteFor, refresher.refreshing, ::Overlays),
  ) { all, fixed, levels, selected, (confirmingUuid, actionsUuid, noteUuid, refreshing) ->
    fun List<ActiveMobileSession>.cards() =
      map { activeSessionCard(it.session, it.readings, levels, selected[it.session.uuid]) }
    val (mic, airBeam) = all.partition { it.session.deviceId == PhoneMicDeviceId }
    val mobile = airBeam.cards()
    val microphone = mic.cards()
    val now = clock.now()
    val fixedCards = fixed.map { activeFixedSessionCard(it, levels, selected[it.uuid], now) }
    val cards = mobile + fixedCards + microphone
    ActiveUiState(
      mobile = mobile,
      fixed = fixedCards,
      microphone = microphone,
      confirmingFinish = cards.firstOrNull { it.uuid == confirmingUuid },
      // Resolved on every emission: a session that leaves the tab closes its sheet.
      actions = cards.firstOrNull { it.uuid == actionsUuid },
      // Notes exist only on mobile sessions (/mobile_sessions/{uuid}/notes): never a fixed card.
      addingNote = (mobile + microphone).firstOrNull { it.uuid == noteUuid }?.uuid,
      refreshing = refreshing,
    )
  }.combine(sections.collapsed) { state, collapsed -> state.copy(collapsed = collapsed) }
    .combine(finishing) { state, now ->
      state.copy(mobile = state.mobile.map { if (it.uuid == now.uuid) it.asFinishing() else it }, finishSync = now.sync)
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveUiState())


  fun selectStream(uuid: String, sensorName: String) = selectedSensors.update { it + (uuid to sensorName) }

  fun toggleSection(section: ActiveSection) = sections.toggle(section)

  /** Pull-to-refresh: the active fixed sessions now, and the whole session lists (docs/SYNC.md §3). */
  fun refresh() {
    fixedSessions.refresh()
    viewModelScope.launch { refresher.refreshNow() }
  }

  fun openActions(uuid: String) {
    actionsFor.value = uuid
  }

  fun closeActions() {
    actionsFor.value = null
  }

  /** The sheet's Add notes: closes it and opens the note sheet in its place, as legacy does. */
  fun addNote(uuid: String) {
    actionsFor.value = null
    noteFor.value = uuid
  }

  fun closeNote() {
    noteFor.value = null
  }

  fun requestFinish(uuid: String) {
    confirming.value = uuid
  }

  /** The sync dialog's "Discard & finish". */
  fun discardAndFinish() {
    viewModelScope.launch { discard() }
  }

  fun closeFinishSync() = closeSync()

  fun dismissFinish() {
    confirming.value = null
  }

  /**
   * "Finish & sync now": free the AirBeam so the sync wizard can connect to it. The session stays
   * DISCONNECTED, the only status sync imports into; the sync finishes it once its data is in.
   */
  suspend fun releaseForSync(uuid: String) = release(uuid)

  fun confirmFinish() {
    val uuid = confirming.value ?: return
    confirming.value = null
    // Fixed sessions run on the AirBeam and the server: nothing local to stop.
    val isFixed = state.value.fixed.any { it.uuid == uuid }
    viewModelScope.launch { if (isFixed) fixedSessions.finish(uuid) else finish(uuid) }
  }
}