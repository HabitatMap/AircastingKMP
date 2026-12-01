package pl.llp.aircasting.mydata

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.llp.aircasting.domain.ThresholdsRepository
import pl.llp.aircasting.domain.session.SessionsRefresh
import pl.llp.aircasting.record.TagSeparators
import pl.llp.aircasting.record.plusTags

/**
 * Where the card's ⋯ menu is: the Actions sheet (Figma 1014:31165), the Edit choice, the Rename (958:14626)
 * or Edit tags (958:14911) sheet, or the delete dialog (958:14440).
 */
enum class MenuStep { Actions, Edit, Rename, EditTags, ConfirmDelete }

enum class EditError { EmptyName, Failed }

/** The Rename / Edit tags draft. [tagDraft]: the word still being typed, not a chip yet. */
data class EditForm(
  val name: String,
  val tags: List<String>,
  val tagDraft: String = "",
  val saving: Boolean = false,
  val error: EditError? = null,
)

data class PastSessionMenu(val card: PastSessionCard, val step: MenuStep, val form: EditForm? = null)

data class PastSessionsUiState(
  val sessions: List<PastSessionCard> = emptyList(),
  /** Null = closed. */
  val menu: PastSessionMenu? = null,
  /** A list walk is running: the pull-to-refresh indicator. */
  val refreshing: Boolean = false,
)

class PastSessionsViewModel(
  private val sessions: PastSessionsRepository,
  private val edits: SessionEdits,
  thresholds: ThresholdsRepository,
  private val refresher: SessionsRefresh,
) : ViewModel() {
  /** Chosen chip per session uuid, in memory only — same as ActiveViewModel. */
  private val selectedSensors = MutableStateFlow(emptyMap<String, String>())

  /** By uuid, resolved to its card in [state]: the card stays current, and a session that's gone closes it. */
  private data class OpenMenu(val uuid: String, val step: MenuStep, val form: EditForm? = null)
  private val menu = MutableStateFlow<OpenMenu?>(null)

  val state: StateFlow<PastSessionsUiState> = combine(
    sessions.observe(),
    thresholds.observe(),
    selectedSensors,
    menu,
    refresher.refreshing,
  ) { all, levels, selected, open, refreshing ->
    val cards = all.map { pastSessionCard(it, levels, selected[it.session.uuid]) }
    PastSessionsUiState(
      sessions = cards,
      menu = open?.let { m -> cards.firstOrNull { it.uuid == m.uuid }?.let { PastSessionMenu(it, m.step, m.form) } },
      refreshing = refreshing,
    )
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PastSessionsUiState())

  /** Pull-to-refresh: every session the user owns, whatever the throttle (docs/SYNC.md §3). */
  fun refresh() {
    viewModelScope.launch { refresher.refreshNow() }
  }

  /** The screen came on screen (also back from the background): walks unless it just did. */
  fun onShown() {
    viewModelScope.launch { refresher.refreshIfStale() }
  }

  fun selectStream(uuid: String, sensorName: String) = selectedSensors.update { it + (uuid to sensorName) }

  fun openActions(uuid: String) {
    menu.value = OpenMenu(uuid, MenuStep.Actions)
  }

  /** Delete in the Actions sheet: the sheet gives way to the confirmation dialog. */
  fun requestDelete() = menu.update { it?.copy(step = MenuStep.ConfirmDelete) }

  /** Cancel / Done / swipe on a sheet, Keep in the dialog. */
  fun closeMenu() {
    menu.value = null
  }

  fun confirmDelete() {
    val open = menu.value?.takeIf { it.step == MenuStep.ConfirmDelete } ?: return
    menu.value = null
    viewModelScope.launch { sessions.delete(open.uuid) }
  }

  fun openEdit() = menu.update { it?.copy(step = MenuStep.Edit) }

  fun openRename() = startEditing(MenuStep.Rename)

  fun openEditTags() = startEditing(MenuStep.EditTags)

  /** Both sheets start from the session as it is now and save name and tags together. */
  private fun startEditing(step: MenuStep) {
    val open = menu.value ?: return
    val card = state.value.sessions.firstOrNull { it.uuid == open.uuid } ?: return
    menu.value = open.copy(step = step, form = EditForm(card.name, card.tags))
  }

  fun editName(name: String) = editForm { it.copy(name = name, error = null) }

  /** As the new-session wizard: a space or comma ends a tag (`tag_list` is space-separated). */
  fun editTagDraft(text: String) = editForm { form ->
    val words = text.split(TagSeparators)
    form.copy(tags = form.tags.plusTags(words.dropLast(1)), tagDraft = words.last())
  }

  fun removeTag(tag: String) = editForm { it.copy(tags = it.tags - tag) }

  /** Save or Done. The word still being typed counts as a tag. */
  fun save() {
    val open = menu.value ?: return
    val form = open.form?.takeUnless { it.saving } ?: return
    val name = form.name.trim()
    if (name.isEmpty()) return editForm { it.copy(error = EditError.EmptyName) }
    val tags = form.tags.plusTags(listOf(form.tagDraft))
    editForm { it.copy(saving = true, error = null) }
    viewModelScope.launch {
      if (edits.save(open.uuid, name, tags)) menu.value = null
      else editForm { it.copy(saving = false, error = EditError.Failed) }
    }
  }

  private fun editForm(change: (EditForm) -> EditForm) = menu.update { open ->
    open?.form?.let { open.copy(form = change(it)) } ?: open
  }
}
