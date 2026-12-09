package pl.llp.aircasting.active

import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The Active tab's foldable sections, top to bottom. */
enum class ActiveSection { Mobile, Fixed, Microphone }

/**
 * Which Active sections the user folded. In [Settings], not rememberSaveable: the choice has to
 * outlive the app process, not only a tab switch or a rotation.
 */
class StoredActiveSections(private val settings: Settings) {
  private val _collapsed = MutableStateFlow(
    ActiveSection.entries.filter { settings.getBoolean(it.key, false) }.toSet(),
  )
  val collapsed: StateFlow<Set<ActiveSection>> = _collapsed.asStateFlow()

  fun toggle(section: ActiveSection) {
    val folded = section !in _collapsed.value
    settings.putBoolean(section.key, folded)
    _collapsed.value = if (folded) _collapsed.value + section else _collapsed.value - section
  }
}

// Absent means expanded: what the design draws, and what a new user gets.
private val ActiveSection.key get() = "active_section_collapsed_${name.lowercase()}"
