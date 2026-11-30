package pl.llp.aircasting.mydata

/** Renaming and retagging one of the user's own sessions. */
fun interface SessionEdits {
  /** @return true once saved; false = nothing changed (no connection, server error), try again. */
  suspend fun save(uuid: String, name: String, tags: List<String>): Boolean
}
