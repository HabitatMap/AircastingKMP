package pl.llp.aircasting

private const val ExperimentalUrl = "https://experimental.aircasting.org"
private const val ProductionUrl = "https://aircasting.org"

/**
 * Which build this is. Each platform passes its own build's name: the build type on Android, the
 * `APP_ENVIRONMENT` build setting on iOS (Config.xcconfig).
 *
 * @property id the build's name, and the environment to filter by in Sentry.
 * @property backendUrl the server used unless the user sets a custom one.
 */
enum class AppEnvironment(val id: String, val backendUrl: String) {
  Debug("debug", ExperimentalUrl),
  /** The release build on the experimental server, tested before each release. */
  Qa("qa", ExperimentalUrl),
  Release("release", ProductionUrl);

  companion object {
    /** Fails on an unknown name: a misconfigured build must not quietly pick a server. */
    fun of(id: String?): AppEnvironment =
      entries.find { it.id == id } ?: error("Unknown app environment: $id")
  }
}
