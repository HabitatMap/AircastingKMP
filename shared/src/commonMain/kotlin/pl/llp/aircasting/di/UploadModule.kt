package pl.llp.aircasting.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.dsl.module
import pl.llp.aircasting.data.network.upload.FixedStorageUploader
import pl.llp.aircasting.data.network.upload.MobileMeasurementUploader
import pl.llp.aircasting.data.network.upload.MobileNoteUploader
import pl.llp.aircasting.data.network.upload.MobileSessionUpload
import pl.llp.aircasting.data.network.upload.MobileUploadLoop
import pl.llp.aircasting.data.network.upload.SessionUpload
import pl.llp.aircasting.data.network.upload.SessionUploader
import pl.llp.aircasting.domain.session.NoteOutbox
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.UploadOutbox

val uploadModule = module {
  single { MobileMeasurementUploader(get(), get(), get(), get()) }
  single { FixedStorageUploader(get(), get(), get()) }
  single { MobileNoteUploader(get(), get(), get()) }
  single { MobileSessionUpload(get(), get(), get(), get(), get(), get()) }
  single<SessionUploader> { SessionUpload(get(), get(), get(), get<MobileSessionUpload>(), get()) }
  single {
    MobileUploadLoop(
      // A pending note is upload work too, even when no measurement is queued.
      sessionsWithPending = combine(
        get<UploadOutbox>().observeSessionsWithPending(),
        get<NoteOutbox>().observeSessionsWithPending(),
      ) { measurements, notes -> (measurements + notes).distinct() },
      // Both go at once, without the batching wait: a finish, and a delete made on the phone.
      sessionsAwaitingFinish = combine(
        get<SessionRepository>().observeAwaitingFinish(),
        get<SessionRepository>().observeDeleted(),
      ) { finished, deleted -> (finished + deleted).distinct() },
      sessionsWithNoteChanges = get<NoteOutbox>().observeSessionsWithPending(),
      uploader = get(),
    )
  }
}
