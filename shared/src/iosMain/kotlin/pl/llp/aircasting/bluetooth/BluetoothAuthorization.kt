package pl.llp.aircasting.bluetooth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCentralManagerOptionShowPowerAlertKey
import platform.CoreBluetooth.CBManager
import platform.CoreBluetooth.CBManagerAuthorization
import platform.darwin.NSObject

/**
 * The app's Bluetooth authorization, observable. iOS has no request call: creating the first
 * CBCentralManager is what shows the prompt. So nothing may create one before [request], or the
 * prompt appears wherever that happens to be.
 */
internal object BluetoothAuthorization {
  private val _status = MutableStateFlow(CBManager.authorization)
  val status: StateFlow<CBManagerAuthorization> = _status.asStateFlow()

  // Both held here: CBCentralManager keeps its delegate weakly, and the manager must outlive the prompt.
  private var prompter: CBCentralManager? = null
  private val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
    // queue = null: called on main once the user answers.
    override fun centralManagerDidUpdateState(central: CBCentralManager) = refresh()
  }

  /** Shows the system prompt; a no-op once iOS has asked. */
  fun request() {
    if (prompter != null) return
    prompter = CBCentralManager(
      delegate = delegate,
      queue = null,
      options = mapOf<Any?, Any>(CBCentralManagerOptionShowPowerAlertKey to false),
    )
  }

  /** Re-reads the status, e.g. after the user comes back from Settings. */
  fun refresh() {
    _status.value = CBManager.authorization
  }
}
