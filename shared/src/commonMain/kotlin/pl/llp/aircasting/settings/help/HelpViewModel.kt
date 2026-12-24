package pl.llp.aircasting.settings.help

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.AuthState
import pl.llp.aircasting.diagnostics.ProblemReporter

sealed interface HelpScreenState {
  data object Loading : HelpScreenState
  data class Content(val links: HelpLinks) : HelpScreenState
  data object Error : HelpScreenState
}

class HelpViewModel(
  private val repository: HelpRepository,
  private val auth: AuthSession,
  private val problems: ProblemReporter,
) : ViewModel() {

  private val log = Logger.withTag("Help")

  private val _state = MutableStateFlow<HelpScreenState>(HelpScreenState.Loading)
  val state: StateFlow<HelpScreenState> = _state.asStateFlow()

  /** What the "include my email" box offers to send; null when there is none, and then no box. */
  val accountEmail: String? get() = (auth.state.value as? AuthState.SignedIn)?.profile?.email

  /** The email goes only when the user ticked the box. */
  fun reportProblem(note: String, includeEmail: Boolean) =
    problems.report(note, accountEmail.takeIf { includeEmail })

  fun load(locale: String) = viewModelScope.launch {
    _state.value = HelpScreenState.Loading
    _state.value = runCatching { repository.links(locale) }.fold(
      onSuccess = HelpScreenState::Content,
      onFailure = {
        log.w(it) { "app config load failed" }
        HelpScreenState.Error
      },
    )
  }
}