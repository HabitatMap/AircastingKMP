package pl.llp.aircasting.data.network

import co.touchlab.kermit.Logger
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import pl.llp.aircasting.export.ExportResult
import pl.llp.aircasting.export.SessionExport

/**
 * `GET /api/sessions/export_by_uuid.json` (not on v3 yet, public). The spec answers 400 for an unknown
 * uuid: on the phone that is a session the upload loop hasn't created there yet. Legacy shows "upload
 * pending" for any refusal (`SessionUploadPendingError`); here only 400 means that.
 */
class RemoteSessionExport(private val api: ExportApi) : SessionExport {
  private val log = Logger.withTag("SessionExport")

  override suspend fun send(uuid: String, email: String): ExportResult = try {
    api.exportSession(email, uuid)
    ExportResult.Sent
  } catch (e: CancellationException) {
    throw e
  } catch (e: ClientRequestException) {
    log.w(e) { "$uuid: export refused" }
    if (e.response.status == HttpStatusCode.BadRequest) ExportResult.NotUploaded else ExportResult.Failed
  } catch (e: Exception) {
    log.w(e) { "$uuid: export failed" }
    ExportResult.Failed
  }
}
