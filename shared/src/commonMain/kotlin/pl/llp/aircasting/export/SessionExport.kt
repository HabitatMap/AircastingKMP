package pl.llp.aircasting.export

/** How asking the server to email a session's CSV went. */
enum class ExportResult {
  /** The server queued the email. */
  Sent,

  /** The server doesn't know the session yet: a mobile session still uploading. Try again later. */
  NotUploaded,

  /** No connection or a server error. */
  Failed,
}

/** The server builds the CSV and emails it (legacy `ExportSessionService`); the phone writes no file. */
fun interface SessionExport {
  suspend fun send(uuid: String, email: String): ExportResult
}
