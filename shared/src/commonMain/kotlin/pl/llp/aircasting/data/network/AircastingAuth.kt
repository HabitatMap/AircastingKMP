package pl.llp.aircasting.data.network


import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.basicAuth
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders

fun HttpRequestBuilder.aircastingBearerAuth(userToken: String) {
  header(HttpHeaders.Authorization, "Bearer $userToken")
}

/**
 * The pre-v3 token scheme: HTTP Basic, token as the username, a literal `X` as the password
 * (`Api::BaseController#authenticate_user_from_token!`). Only for endpoints the backend hasn't moved to
 * Bearer yet — today the threshold alerts.
 */
fun HttpRequestBuilder.aircastingTokenBasicAuth(userToken: String) {
  basicAuth(userToken, "X")
}
/**
 * Fixed session measurement upload token: HTTP Bearer with the session_token.
 */
fun HttpRequestBuilder.aircastingSessionTokenAuth(sessionToken: String) {
  header(HttpHeaders.Authorization, "Bearer $sessionToken")
}