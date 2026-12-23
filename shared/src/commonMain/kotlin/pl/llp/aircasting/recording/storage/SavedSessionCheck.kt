package pl.llp.aircasting.recording.storage

import co.touchlab.kermit.Logger
import pl.llp.aircasting.bluetooth.AirBeamLink
import pl.llp.aircasting.bluetooth.v2_firmware_specific.DeviceReportedState
import pl.llp.aircasting.domain.session.SessionRepository

/** What became of the session a Mini V2 still holds. */
enum class SavedSession {
  /** The user's, and on this phone: it can be synced. */
  OnPhone,

  /** On the account but not on this phone, or the server couldn't be asked: can't be synced here. */
  NotOnPhone,

  /** Not on the account: deleted from the device. */
  Discarded,

  /** Not on the account, but the device didn't delete it. */
  DiscardFailed,
}

/**
 * Whose session the connected Mini V2 still holds; someone else's is deleted on the spot. Null when it
 * holds none, and for every other AirBeam. Legacy never checks the owner (`03-storage-sync.md` decision 8).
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
    return when {
      sessions.find(uuid) != null -> SavedSession.OnPhone
      accountHas(uuid) != false -> SavedSession.NotOnPhone
      link.discardSavedSession() -> SavedSession.Discarded
      else -> SavedSession.DiscardFailed
    }.also { log.i { "$uuid: $it" } }
  }
}
