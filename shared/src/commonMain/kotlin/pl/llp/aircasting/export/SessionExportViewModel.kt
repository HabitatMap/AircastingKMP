package pl.llp.aircasting.export

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.llp.aircasting.data.auth.AuthSession
import pl.llp.aircasting.data.auth.AuthState

enum class ExportError { InvalidEmail, NotUploaded, Failed }

/** The CSV Export sheet (Figma 717:4362) for session [uuid]. [sent]: the server took it; the sheet says so. */
data class ExportForm(
  val uuid: String,
  val email: String,
  val sending: Boolean = false,
  val error: ExportError? = null,
  val sent: Boolean = false,
)

/**
 * "Export to CSV" from a card's ⋯ menu, on My Data and Active alike. The server builds the CSV and emails it
 * (legacy `ShareSessionBottomSheet` → `ExportSessionService`); the field starts with the account's email.
 */
class SessionExportViewModel(
  private val export: SessionExport,
  private val auth: AuthSession,
) : ViewModel() {
  private val _form = MutableStateFlow<ExportForm?>(null)

  /** Null = closed. */
  val form: StateFlow<ExportForm?> = _form.asStateFlow()

  fun open(uuid: String) {
    val email = (auth.state.value as? AuthState.SignedIn)?.profile?.email.orEmpty()
    _form.value = ExportForm(uuid, email)
  }

  fun close() {
    _form.value = null
  }

  fun editEmail(email: String) = _form.update { it?.copy(email = email, error = null) }

  /** Send or Done. */
  fun send() {
    val form = _form.value?.takeUnless { it.sending || it.sent } ?: return
    val email = form.email.trim()
    if (!EmailPattern.matches(email)) return _form.update { it?.copy(error = ExportError.InvalidEmail) }
    _form.update { it?.copy(sending = true, error = null) }
    viewModelScope.launch {
      val result = export.send(form.uuid, email)
      // Only the sheet this send belongs to: it may have been closed, or reopened on another session.
      _form.update { current ->
        current?.takeIf { it.uuid == form.uuid }?.copy(
          sending = false,
          sent = result == ExportResult.Sent,
          error = when (result) {
            ExportResult.Sent -> null
            ExportResult.NotUploaded -> ExportError.NotUploaded
            ExportResult.Failed -> ExportError.Failed
          },
        ) ?: current
      }
    }
  }
}

/** Android's `Patterns.EMAIL_ADDRESS`, which legacy `isValidEmail` uses: common code has no Patterns. */
private val EmailPattern = Regex(
  "[a-zA-Z0-9+._%\\-]{1,256}@[a-zA-Z0-9][a-zA-Z0-9\\-]{0,64}(\\.[a-zA-Z0-9][a-zA-Z0-9\\-]{0,25})+",
)
