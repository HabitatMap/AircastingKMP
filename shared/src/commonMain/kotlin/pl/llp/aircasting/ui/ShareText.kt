package pl.llp.aircasting.ui

import androidx.compose.runtime.Composable

/**
 * Opens the platform share sheet with [text] (Android's chooser, iOS's UIActivityViewController).
 * [subject] is the email subject where the target app has one. Platform code: Compose has no share API.
 */
@Composable
expect fun rememberShareText(): (text: String, subject: String) -> Unit
