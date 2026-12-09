package pl.llp.aircasting.active

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredActiveSectionsTest {
  @Test
  fun `every section starts expanded on a first launch`() {
    assertEquals(emptySet(), StoredActiveSections(MapSettings()).collapsed.value)
  }

  @Test
  fun `a folded section stays folded after a restart`() {
    val storage = MapSettings()
    StoredActiveSections(storage).toggle(ActiveSection.Fixed)

    // A new instance over the same storage is what a cold start sees.
    assertEquals(setOf(ActiveSection.Fixed), StoredActiveSections(storage).collapsed.value)
  }

  @Test
  fun `toggling again unfolds the section and that survives a restart too`() {
    val storage = MapSettings()
    val sections = StoredActiveSections(storage)
    sections.toggle(ActiveSection.Mobile)
    sections.toggle(ActiveSection.Microphone)
    sections.toggle(ActiveSection.Mobile)

    assertEquals(setOf(ActiveSection.Microphone), sections.collapsed.value)
    assertEquals(setOf(ActiveSection.Microphone), StoredActiveSections(storage).collapsed.value)
  }
}
