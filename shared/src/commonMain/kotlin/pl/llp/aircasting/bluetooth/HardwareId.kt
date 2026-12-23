package pl.llp.aircasting.bluetooth

/**
 * The AirBeam's own id, taken from its name: what the backend gets as `mac_address`. Unlike [DeviceId]
 * it is the same on Android and iOS (DOMAIN_KNOWLEDGE.md "Device identity"). Legacy `DeviceItem.id`.
 */
val DiscoveredAirBeam.hardwareId: String
  get() = normalizeAirBeamName(name).split(':', '-').drop(1).lastOrNull()?.ifBlank { null } ?: id.value

/**
 * Mini V2 firmware 1.0.0 advertises `AirBeamMini:24:58:7C:AC:A6:B6`: with colons, and with the BLE
 * address, which is the base address plus 2. Every other version has `AirBeamMini:24587CACA6B4`.
 * Legacy `DeviceItem.normalizeName`.
 */
fun normalizeAirBeamName(name: String): String {
  if (!name.contains("airbeammini", ignoreCase = true) || name.count { it == ':' } <= 1) return name
  val digits = name.substringAfter(':').replace(":", "")
  val bleAddress = digits.toLongOrNull(16) ?: return name
  val base = (bleAddress - 2).coerceAtLeast(0).toString(16).uppercase().padStart(digits.length, '0')
  return "${name.substringBefore(':')}:$base"
}
