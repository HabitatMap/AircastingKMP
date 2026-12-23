package pl.llp.aircasting.recording

/**
 * Keeps the phone from sleeping through long work, such as an AirBeam storage sync that runs for
 * minutes. Android: a partial wake lock with a safety timeout. iOS: the idle timer is disabled
 * (there is no wake lock; the `bluetooth-central` background mode keeps BLE going).
 */
interface KeepAwake {
  fun acquire()
  fun release()
}
