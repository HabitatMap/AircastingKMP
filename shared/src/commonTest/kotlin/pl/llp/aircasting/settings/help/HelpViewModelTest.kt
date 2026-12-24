package pl.llp.aircasting.settings.help

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import kotlin.getOrThrow
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class HelpViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val auth = StoredAuthSession(MapSettings()).apply { start("tok", AccountProfile("ada", "ada@example.com")) }
  private val reports = mutableListOf<Pair<String, String?>>()

  private fun viewModel(repo: HelpRepository = FakeHelpRepository(Result.success(LINKS))) =
    HelpViewModel(repo, auth, { note, email -> reports += note to email })

  @Test
  fun loads_the_links_for_the_given_locale() = runTest {
    val repo = FakeHelpRepository(Result.success(LINKS))
    val vm = viewModel(repo)
    assertEquals(HelpScreenState.Loading, vm.state.value)

    vm.load("fr"); testScheduler.advanceUntilIdle()

    assertEquals(HelpScreenState.Content(LINKS), vm.state.value)
    assertEquals(listOf("fr"), repo.locales)
  }

  @Test
  fun a_failed_load_is_Error() = runTest {
    val vm = viewModel(FakeHelpRepository(Result.failure(RuntimeException("offline"))))

    vm.load("en-US"); testScheduler.advanceUntilIdle()

    assertEquals(HelpScreenState.Error, vm.state.value)
  }

  @Test
  fun retrying_after_an_error_shows_the_links() = runTest {
    val repo = FakeHelpRepository(Result.failure(RuntimeException("offline")))
    val vm = viewModel(repo)
    vm.load("en-US"); testScheduler.advanceUntilIdle()

    repo.result = Result.success(LINKS)
    vm.load("en-US"); testScheduler.advanceUntilIdle()

    assertEquals(HelpScreenState.Content(LINKS), vm.state.value)
  }

  @Test
  fun `a report leaves the email out unless the user ticks the box`() {
    viewModel().reportProblem("no readings", includeEmail = false)

    assertEquals(listOf<Pair<String, String?>>("no readings" to null), reports)
  }

  @Test
  fun `a report carries the account email when the user ticks the box`() {
    viewModel().reportProblem("no readings", includeEmail = true)

    assertEquals(listOf<Pair<String, String?>>("no readings" to "ada@example.com"), reports)
  }

  @Test
  fun `there is no email to offer when signed out`() {
    auth.end()
    val vm = viewModel()

    assertNull(vm.accountEmail)
    vm.reportProblem("no readings", includeEmail = true)
    assertEquals(listOf<Pair<String, String?>>("no readings" to null), reports)
  }
}

private val LINKS = HelpLinks(
  help = listOf(HelpLink("FAQ", "https://www.habitatmap.org/airbeam/faq")),
  actions = listOf(HelpLink("Air Quality 101", "https://aircastingactions.org/air-quality-101/")),
)

private class FakeHelpRepository(var result: Result<HelpLinks>) : HelpRepository {
  val locales = mutableListOf<String>()
  override suspend fun links(locale: String): HelpLinks {
    locales += locale
    return result.getOrThrow()
  }
}