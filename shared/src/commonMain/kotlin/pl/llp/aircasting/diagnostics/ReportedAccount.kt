package pl.llp.aircasting.diagnostics

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import pl.llp.aircasting.data.auth.AuthState
import pl.llp.aircasting.settings.app.AppPreferences

/**
 * The account id to put on reports; null when signed out. Also null on a custom data server: its account 42
 * is someone else than HabitatMap's, and Sentry would merge the two.
 */
fun reportedAccount(auth: Flow<AuthState>, preferences: Flow<AppPreferences>): Flow<Long?> =
  combine(auth, preferences) { state, prefs ->
    (state as? AuthState.SignedIn)?.profile?.id.takeIf { prefs.dataServerUrl == null }
  }.distinctUntilChanged()
