package pl.llp.aircasting.recording.storage

import co.touchlab.kermit.Logger
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.v2_firmware_specific.DeviceReportedState
import pl.llp.aircasting.domain.session.SessionRepository
import pl.llp.aircasting.domain.session.SessionStatus
import pl.llp.aircasting.domain.session.SessionType

/** What became of the session a Mini V2 still holds. */
enum class SavedSession {
  /** On this phone and still open (or fixed): it can be synced. */
  OnPhone,

  /** On the account but not on this phone, or the server couldn't be asked: can't be synced here. */
  NotOnPhone,

  /** Not on the account, or a mobile session already finished: deleted from the device. */
  Discarded,

  /** Should be deleted, but the device didn't do it. */
  DiscardFailed,
}

/**
 * What to do with the session the connected Mini V2 still holds. Someone else's, or a finished mobile
 * one, is deleted on the spot. Null when it holds none, and for every other AirBeam. Legacy checks
 * neither (`03-storage-sync.md` decision 8).
 */
class SavedSessionCheck(
  private val link: AirBeamLink,
  private val sessions: SessionRepository,
  /** Null when the server couldn't be asked: then nothing is deleted. */
  private val accountHas: suspend (uuid: String) -> Boolean?,
) {
  private val log = Logger.withTag("SavedSession")

  suspend operator fun invoke(): SavedSession? {
    val uuid = (link.deviceState as? DeviceReportedState.HasSavedSession)?.sessionUuid?.toString() ?: return null
    val session = sessions.find(uuid)
    // Takes no more readings: MobileStorageImporter would drop them all.
    val closed = session?.type == SessionType.MOBILE && session.status == SessionStatus.FINISHED
    return when {
      session != null && !closed -> SavedSession.OnPhone
      session == null && accountHas(uuid) != false -> SavedSession.NotOnPhone
      link.discardSavedSession() -> SavedSession.Discarded
      else -> SavedSession.DiscardFailed
    }.also { log.i { "$uuid: $it" } }
  }
}
