package pl.llp.aircasting.recording.storage

import kotlinx.coroutines.flow.MutableStateFlow
import pl.llp.aircasting.bluetooth.storage.StorageStep

/**
 * What a storage sync is doing right now, for the report keys. One for the app, unlike [StorageSyncer]:
 * each wizard has its own.
 */
class SyncActivity {
  val phase = MutableStateFlow(Off)

  companion object {
    const val Off = "off"
    const val Starting = "starting"
    const val Uploading = "uploading"
    const val Clearing = "clearing"

    /** [step] is null for a Mini V2, and until the first file starts. */
    fun downloading(step: StorageStep? = null) = listOfNotNull("downloading", step).joinToString(" ")
  }
}
