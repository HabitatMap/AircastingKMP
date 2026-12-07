package pl.llp.aircasting.bluetooth.storage

/**
 * Turns BLE notification text back into whole lines. Old V1 firmware can split one CSV line
 * across two notifications, so a line is only complete once its `\n` has arrived.
 */
class LineAssembler {
  private val pending = StringBuilder()

  /** Appends [chunk]; returns the lines it completed. The unterminated rest waits for the next chunk. */
  fun feed(chunk: String): List<String> {
    pending.append(chunk)
    val lastBreak = pending.lastIndexOf("\n")
    if (lastBreak < 0) return emptyList()
    val complete = pending.substring(0, lastBreak)
    pending.deleteRange(0, lastBreak + 1)
    return complete.split('\n').mapNotNull { it.trim().ifEmpty { null } }
  }

  /** Hands out whatever is left without a terminator — the step ended, so it is a line too. */
  fun flush(): List<String> {
    val rest = pending.toString().trim()
    pending.clear()
    return listOfNotNull(rest.ifEmpty { null })
  }
}