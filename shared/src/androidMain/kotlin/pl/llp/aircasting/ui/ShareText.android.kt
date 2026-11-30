package pl.llp.aircasting.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberShareText(): (text: String, subject: String) -> Unit {
  val context = LocalContext.current
  return remember(context) {
    { text, subject ->
      val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_SUBJECT, subject)
      }
      context.startActivity(Intent.createChooser(send, null))
    }
  }
}
