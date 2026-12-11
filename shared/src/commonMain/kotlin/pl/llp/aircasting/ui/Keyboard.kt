package pl.llp.aircasting.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager

/**
 * A tap that nothing inside takes (buttons, fields and scrolls consume theirs) drops focus, which
 * closes the keyboard. iOS number and decimal pads have no return key, so this is their only way out.
 * Dialogs and bottom sheets are windows of their own: give them this too, the app root can't see them.
 */
@Composable
fun Modifier.clearFocusOnTap(): Modifier {
  val focus = LocalFocusManager.current
  return pointerInput(focus) { detectTapGestures(onTap = { focus.clearFocus() }) }
}
