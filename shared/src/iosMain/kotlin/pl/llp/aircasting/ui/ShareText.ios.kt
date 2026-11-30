package pl.llp.aircasting.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController
import pl.llp.aircasting.notes.topViewController

@Composable
actual fun rememberShareText(): (text: String, subject: String) -> Unit = remember {
  { text, _ ->
    // iOS takes no subject alongside plain text; the text carries the message.
    val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
    val top = topViewController() ?: return@remember
    // An iPad shows it as a popover, which needs an anchor or UIKit throws.
    sheet.popoverPresentationController?.sourceView = top.view
    top.presentViewController(sheet, animated = true, completion = null)
  }
}
