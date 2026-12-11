package pl.llp.aircasting.bluetooth

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCentralManagerOptionShowPowerAlertKey
import platform.CoreBluetooth.CBManagerAuthorizationNotDetermined
import platform.CoreBluetooth.CBManagerStatePoweredOff
import platform.darwin.NSObject

class IosBluetoothRadio : BluetoothRadio {
  private var alertManager: CBCentralManager? = null

  // Until iOS has asked, watching would create the first CBCentralManager and so show the prompt
  // (on the method step, where the wizard starts watching). Report "on" until then: the wizard
  // reaches the Bluetooth permission screen, whose Allow asks, and watching starts once answered.
  @OptIn(ExperimentalCoroutinesApi::class)
  override val isOff: Flow<Boolean> = BluetoothAuthorization.status
    .flatMapLatest { if (it == CBManagerAuthorizationNotDetermined) flowOf(false) else watchPower() }
    .distinctUntilChanged()

  private fun watchPower(): Flow<Boolean> = callbackFlow {
    val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
      override fun centralManagerDidUpdateState(central: CBCentralManager) {
        trySend(central.state == CBManagerStatePoweredOff)
      }
    }
    // Observing stays silent; only requestEnable() is allowed to raise the system alert.
    val manager = CBCentralManager(
      delegate = delegate,
      queue = null,
      options = mapOf<Any?, Any>(CBCentralManagerOptionShowPowerAlertKey to false),
    )
    // CBCentralManager holds its delegate weakly — referencing it here keeps it alive while collected.
    awaitClose { if (manager.delegate === delegate) manager.delegate = null }
  }

  override fun requestEnable() {
    // A manager created with ShowPowerAlert while Bluetooth is off makes iOS show "Turn On Bluetooth".
    alertManager = CBCentralManager(
      delegate = null,
      queue = null,
      options = mapOf<Any?, Any>(CBCentralManagerOptionShowPowerAlertKey to true),
    )
  }
}