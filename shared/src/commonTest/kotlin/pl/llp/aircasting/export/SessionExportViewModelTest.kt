package pl.llp.aircasting.export

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import pl.llp.aircasting.data.auth.AccountProfile
import pl.llp.aircasting.data.auth.StoredAuthSession
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Records each request; answers [result]. */
class FakeSessionExport : SessionExport {
  var result = ExportResult.Sent
  val sent = mutableListOf<Pair<String, String>>()
  override suspend fun send(uuid: String, email: String): ExportResult {
    sent += uuid to email
    return result
  }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SessionExportViewModelTest {
  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
  @AfterTest
  fun tearDown() = Dispatchers.resetMain()

  private val export = FakeSessionExport()
  private val auth = StoredAuthSession(MapSettings()).apply { start("tok", AccountProfile("me", "me@example.com")) }
  private val vm = SessionExportViewModel(export, auth)

  @Test
  fun opens_on_the_session_with_the_account_email_filled_in() {
    vm.open(UUID)

    assertEquals(ExportForm(UUID, email = "me@example.com"), vm.form.value)
  }

  @Test
  fun opens_with_an_empty_field_when_no_account_email_is_known() {
    auth.end()

    vm.open(UUID)

    assertEquals("", vm.form.value?.email)
  }

  @Test
  fun send_asks_for_the_session_at_the_trimmed_address_and_reports_it_sent() = runTest {
    vm.open(UUID)
    vm.editEmail("  other@example.org ")

    vm.send()
    advanceUntilIdle()

    assertEquals(listOf(UUID to "other@example.org"), export.sent)
    assertTrue(vm.form.value!!.sent)
  }

  /** Legacy `isValidEmail`: Android's `Patterns.EMAIL_ADDRESS`. Nothing goes to the server. */
  @Test
  fun an_invalid_address_is_flagged_and_not_sent() = runTest {
    vm.open(UUID)
    vm.editEmail("not-an-email")

    vm.send()
    advanceUntilIdle()

    assertEquals(ExportError.InvalidEmail, vm.form.value?.error)
    assertTrue(export.sent.isEmpty())
  }

  @Test
  fun a_session_not_on_the_server_yet_says_to_try_later() = runTest {
    export.result = ExportResult.NotUploaded
    vm.open(UUID)

    vm.send()
    advanceUntilIdle()

    assertEquals(ExportForm(UUID, "me@example.com", error = ExportError.NotUploaded), vm.form.value)
  }

  @Test
  fun a_failure_keeps_the_form_to_try_again() = runTest {
    export.result = ExportResult.Failed
    vm.open(UUID)

    vm.send()
    advanceUntilIdle()

    assertEquals(ExportForm(UUID, "me@example.com", error = ExportError.Failed), vm.form.value)
  }

  @Test
  fun editing_the_address_clears_the_error() = runTest {
    vm.open(UUID)
    vm.editEmail("bad")
    vm.send()
    advanceUntilIdle()

    vm.editEmail("me@example.com")

    assertNull(vm.form.value?.error)
  }

  @Test
  fun close_closes_the_sheet() {
    vm.open(UUID)

    vm.close()

    assertNull(vm.form.value)
  }

  private companion object {
    const val UUID = "8d7a3f2e-0000-4000-8000-000000000001"
  }
}
