package pl.llp.aircasting.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.DefaultRequest
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import pl.llp.aircasting.AppEnvironment

/**
 * AirCasting requires HTTPS for all traffic to prevent 301 redirects from dropping POST bodies.
 * Strips trailing slashes, enforces the https:// protocol, and preserves custom ports.
 */
fun normalizeBackendUrl(url: String): String {
  val trimmed = url.trim().removeSuffix("/")
  return when {
    trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
    trimmed.startsWith("https://", ignoreCase = true) -> trimmed
    else -> "https://$trimmed"
  }
}
/**
 * Builds the AirCasting HttpClient over a given engine. Tests inject MockEngine;
 * DI injects the platform engine (OkHttp on Android, Darwin on iOS) and the build's server; the default
 * [baseUrl] is for tests.
 */
fun createAircastingHttpClient(
  engine: HttpClientEngine,
  baseUrl: () -> String = { AppEnvironment.Debug.backendUrl },
): HttpClient = HttpClient(engine) {
  expectSuccess = true // 401/5xx throw instead of surfacing as JSON-decode errors
  install(ContentNegotiation) { json(AircastingJson) }
  install(DefaultRequest) { url(normalizeBackendUrl(baseUrl())) }
  install(HttpTimeout) // no defaults: each engine keeps its own; a request may set `timeout { }`
}