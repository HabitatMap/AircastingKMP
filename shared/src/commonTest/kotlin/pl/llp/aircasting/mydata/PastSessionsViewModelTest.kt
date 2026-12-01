package pl.llp.aircasting.mydata

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import pl.llp.aircasting.domain.MeasurementLevel
import pl.llp.aircasting.domain.SensorThreshold
import pl.llp.aircasting.domain.session.Session
import pl.llp.aircasting.domain.session.SessionsRefresh
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType
import pl.llp.aircasting.explore.FakeThresholdsRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class FakePastSessionsRepository : PastSessionsRepository {
  val sessions = MutableStateFlow(emptyList<PastSession>())
  val deleted = mutableListOf<String>()
  override fun observe(): Flow<List<PastSession>> = sessions
  override suspend fun delete(uuid: String) {
    deleted += uuid
    sessions.update { all -> all.filterNot { it.session.uuid == uuid } }
  }
}

/** Counts the walks each trigger asks for; [refreshing] is set by the test. */
class FakeSessionsRefresh : SessionsRefresh {
  override val refreshing = MutableStateFlow(false)
  var staleWalks = 0
  var forcedWalks = 0
  override suspend fun refreshIfStale() {
    staleWalks++
  }
  override suspend fun refreshNow() {
    forcedWalks++
  }
}

/** Records each save; answers [succeeds]. */
class FakeSessionEdits : SessionEdits {
  var succeeds = true
  val saved = mutableListOf<Triple<String, String, List<String>>>()
  override suspend fun save(uuid: String, name: String, tags: List<String>): Boolean {
    saved += Triple(uuid, name, tags)
    return succeeds
  }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PastSessionsViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val repo = FakePastSessionsRepository()
  private val edits = FakeSessionEdits()
  private val refresh = FakeSessionsRefresh()
  private val thresholds = FakeThresholdsRepository(
    defaults = listOf(SensorThreshold("AirBeam-PM2.5", 0, 9, 35, 55, 150)),
    aliases = mapOf("AirBeamMini-PM2.5" to "AirBeam-PM2.5"),
  )

  private fun TestScope.subscribedViewModel(): PastSessionsViewModel {
    val vm = PastSessionsViewModel(repo, edits, thresholds, refresh)
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
    advanceUntilIdle() // the first state, as a screen would have shown before any tap
    return vm
  }

  private fun past(uuid: String, pm25Avg: Double = 12.0) = PastSession(
    Session(
      uuid = uuid,
      type = SessionType.MOBILE,
      status = SessionStatus.FINISHED,
      name = uuid,
      tags = emptyList(),
      startTime = Instant.parse("2026-11-23T12:34:00Z"),
      endTime = Instant.parse("2026-11-23T12:34:00Z") + 1.hours,
      timeZone = "Europe/Warsaw",
      measurementInterval = 1.seconds,
      deviceModel = "AirBeamMini",
    ),
    listOf(
      StreamSummary("AirBeamMini-PM1", "µg/m³", 1.0, 1.0, 1.0),
      StreamSummary("AirBeamMini-PM2.5", "µg/m³", pm25Avg, pm25Avg, pm25Avg),
    ),
  )

  @Test
  fun pull_to_refresh_walks_the_session_lists_now() = runTest {
    val vm = subscribedViewModel()

    vm.refresh()
    advanceUntilIdle()

    assertEquals(1, refresh.forcedWalks)
  }

  @Test
  fun coming_on_screen_walks_the_lists_unless_walked_recently() = runTest {
    val vm = subscribedViewModel()

    vm.onShown()
    advanceUntilIdle()

    assertEquals(1, refresh.staleWalks)
    assertEquals(0, refresh.forcedWalks)
  }

  @Test
  fun the_state_shows_the_refresh_indicator_while_a_walk_runs() = runTest {
    val vm = subscribedViewModel()

    refresh.refreshing.value = true
    advanceUntilIdle()
    assertEquals(true, vm.state.value.refreshing)

    refresh.refreshing.value = false
    advanceUntilIdle()
    assertEquals(false, vm.state.value.refreshing)
  }

  @Test
  fun each_past_session_becomes_a_card_in_the_repository_order() = runTest {
    repo.sessions.value = listOf(past("b"), past("a"))
    val vm = subscribedViewModel()
    advanceUntilIdle()

    assertEquals(listOf("b", "a"), vm.state.value.sessions.map { it.uuid })
    assertEquals(MeasurementLevel.MEDIUM, vm.state.value.sessions[0].selected?.avg?.level)
  }

  @Test
  fun selecting_a_chip_changes_only_that_card_and_survives_a_new_list() = runTest {
    repo.sessions.value = listOf(past("a"), past("b"))
    val vm = subscribedViewModel()

    vm.selectStream("a", "AirBeamMini-PM1")
    repo.sessions.value = listOf(past("a", pm25Avg = 40.0), past("b", pm25Avg = 40.0))
    advanceUntilIdle()

    assertEquals(
      listOf("AirBeamMini-PM1", "AirBeamMini-PM2.5"),
      vm.state.value.sessions.map { it.selected?.sensorName },
    )
  }

  @Test
  fun the_actions_menu_opens_on_the_card_it_was_opened_from() = runTest {
    repo.sessions.value = listOf(past("a"), past("b"))
    val vm = subscribedViewModel()

    vm.openActions("b")
    advanceUntilIdle()

    assertEquals("b", vm.state.value.menu?.card?.uuid)
    assertEquals(MenuStep.Actions, vm.state.value.menu?.step)
  }

  @Test
  fun delete_asks_to_confirm_before_deleting_anything() = runTest {
    repo.sessions.value = listOf(past("a"))
    val vm = subscribedViewModel()

    vm.openActions("a")
    vm.requestDelete()
    advanceUntilIdle()

    assertEquals(MenuStep.ConfirmDelete, vm.state.value.menu?.step)
    assertEquals(emptyList(), repo.deleted)
  }

  @Test
  fun confirming_deletes_the_session_and_closes_the_menu() = runTest {
    repo.sessions.value = listOf(past("a"), past("b"))
    val vm = subscribedViewModel()

    vm.openActions("a")
    vm.requestDelete()
    vm.confirmDelete()
    advanceUntilIdle()

    assertEquals(listOf("a"), repo.deleted)
    assertEquals(listOf("b"), vm.state.value.sessions.map { it.uuid })
    assertNull(vm.state.value.menu)
  }

  @Test
  fun keep_closes_the_dialog_and_deletes_nothing() = runTest {
    repo.sessions.value = listOf(past("a"))
    val vm = subscribedViewModel()

    vm.openActions("a")
    vm.requestDelete()
    vm.closeMenu()
    advanceUntilIdle()

    assertNull(vm.state.value.menu)
    assertEquals(emptyList(), repo.deleted)
  }

  /** E.g. deleted from the other My Data screen: no dialog about a card that is gone. */
  @Test
  fun the_menu_closes_when_its_session_leaves_the_list() = runTest {
    repo.sessions.value = listOf(past("a"))
    val vm = subscribedViewModel()

    vm.openActions("a")
    repo.sessions.value = emptyList()
    advanceUntilIdle()

    assertNull(vm.state.value.menu)
  }

  @Test
  fun rename_starts_from_the_current_name() = runTest {
    repo.sessions.value = listOf(past("a"))
    val vm = subscribedViewModel()

    vm.openActions("a")
    vm.openEdit()
    vm.openRename()
    advanceUntilIdle()

    assertEquals(MenuStep.Rename, vm.state.value.menu?.step)
    assertEquals("a", vm.state.value.menu?.form?.name)
  }

  /** Legacy EditSessionBottomSheet refuses an empty name too. */
  @Test
  fun a_blank_name_is_not_saved() = runTest {
    repo.sessions.value = listOf(past("a"))
    val vm = subscribedViewModel()
    vm.openActions("a")
    vm.openEdit()
    vm.openRename()

    vm.editName("  ")
    vm.save()
    advanceUntilIdle()

    assertEquals(EditError.EmptyName, vm.state.value.menu?.form?.error)
    assertEquals(emptyList(), edits.saved)
  }

  @Test
  fun saving_a_new_name_keeps_the_tags_and_closes_the_menu() = runTest {
    repo.sessions.value = listOf(past("a").let { it.copy(session = it.session.copy(tags = listOf("home"))) })
    val vm = subscribedViewModel()
    vm.openActions("a")
    vm.openEdit()
    vm.openRename()

    vm.editName(" Evening walk ")
    vm.save()
    advanceUntilIdle()

    assertEquals(listOf(Triple("a", "Evening walk", listOf("home"))), edits.saved)
    assertNull(vm.state.value.menu)
  }

  /** Online like legacy: nothing changes until the server took it, and the sheet stays to retry. */
  @Test
  fun a_failed_save_keeps_the_sheet_open_with_an_error() = runTest {
    edits.succeeds = false
    repo.sessions.value = listOf(past("a"))
    val vm = subscribedViewModel()
    vm.openActions("a")
    vm.openEdit()
    vm.openRename()

    vm.editName("Evening walk")
    vm.save()
    advanceUntilIdle()

    assertEquals(MenuStep.Rename, vm.state.value.menu?.step)
    assertEquals(EditError.Failed, vm.state.value.menu?.form?.error)
    assertEquals("Evening walk", vm.state.value.menu?.form?.name)
  }

  /** As in the new-session wizard: a space ends a tag, and the word still being typed counts on save. */
  @Test
  fun tags_are_split_on_spaces_and_the_typed_word_is_saved_too() = runTest {
    repo.sessions.value = listOf(past("a").let { it.copy(session = it.session.copy(tags = listOf("home", "bike"))) })
    val vm = subscribedViewModel()
    vm.openActions("a")
    vm.openEdit()
    vm.openEditTags()

    vm.removeTag("bike")
    vm.editTagDraft("school wal")
    advanceUntilIdle()
    assertEquals(listOf("home", "school"), vm.state.value.menu?.form?.tags)
    assertEquals("wal", vm.state.value.menu?.form?.tagDraft)

    vm.editTagDraft("walk")
    vm.save()
    advanceUntilIdle()

    assertEquals(listOf(Triple("a", "a", listOf("home", "school", "walk"))), edits.saved)
  }
}
