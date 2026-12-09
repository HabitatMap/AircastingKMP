package pl.llp.aircasting.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Brand colours with no M3 ColorScheme slot (Figma `material-theme` collection, `Custom/` and
 * `State Layers/` tokens). In light theme most of them equal `primaryContainer` (#00B2EF); in dark
 * they don't, because Figma's dark `primaryContainer` is a deep navy, while the brand cyan stays
 * cyan. Use these wherever the design means "the AirCasting blue" rather than "a primary container".
 */
@Immutable
data class BrandColors(
  /** `Custom/Brand Accent` / `Custom/Nav Active Icon`: brand icons, selected nav icon, tag outlines, cursors. */
  val accent: Color,
  /** Base of `State Layers/Primary Container/Opacity-*`: always used with an alpha, as a selected/hover tint. */
  val tint: Color,
  /** `Custom/Tinted Chip Container`: source tags and the selected nav-item pill. */
  val chipContainer: Color,
  /** `Custom/Slider Handle`: the threshold slider's thumbs. */
  val sliderHandle: Color,
  /** `Custom/Brand/Splash Background`: the splash screen, the same in both themes. */
  val splashBackground: Color,
)

internal val BrandColorsLight = BrandColors(
  accent = Color(0xFF00B2EF),
  tint = Color(0xFF00B2EF),
  chipContainer = Color(0xFFEBF8FE),
  sliderHandle = Color(0xFFFFFFFF),
  splashBackground = Color(0xFF00B2EF),
)

internal val BrandColorsDark = BrandColors(
  accent = Color(0xFF7BD0FF),
  tint = Color(0xFF00B2EF),
  chipContainer = Color(0xFF004F6C),
  sliderHandle = Color(0xFFE5E2E1),
  splashBackground = Color(0xFF00B2EF),
)

val LocalBrandColors = staticCompositionLocalOf { BrandColorsLight }
