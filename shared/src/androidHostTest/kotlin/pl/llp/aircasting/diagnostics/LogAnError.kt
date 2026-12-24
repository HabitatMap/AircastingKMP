// Outside the diagnostics package, like every real caller: that package's frames are trimmed.
package pl.llp.aircasting.tracetest

import co.touchlab.kermit.Logger

fun logAnError(log: Logger) = log.e { "rows unsendable" }
