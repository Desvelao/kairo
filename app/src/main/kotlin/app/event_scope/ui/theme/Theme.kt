package app.event_scope.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Colours of the "Ops" art direction (Grafana-style panels) that Material's scheme has no slot for. */
data class OpsColors(
    val background: Color, val panel: Color, val border: Color, val controlBorder: Color, val chipActive: Color,
    val text: Color, val textStrong: Color, val muted: Color, val link: Color,
    val green: Color, val yellow: Color, val blue: Color, val red: Color, val orange: Color,
    val stop: Color, val onStop: Color, val onAccent: Color,
) {
    val accent get() = green
}

val DarkOps = OpsColors(
    background = Color(0xFF111217), panel = Color(0xFF181B1F), border = Color(0xFF24292E), controlBorder = Color(0xFF2F3338),
    chipActive = Color(0xFF22252B), text = Color(0xFFCCCCDC), textStrong = Color(0xFFFFFFFF), muted = Color(0xFF8E8E98),
    link = Color(0xFF6E9FFF), green = Color(0xFF73BF69), yellow = Color(0xFFFADE2A), blue = Color(0xFF5794F2),
    red = Color(0xFFF2495C), orange = Color(0xFFFF9830), stop = Color(0xFFD10E5C), onStop = Color(0xFFFFFFFF),
    onAccent = Color(0xFF111217),
)

/** Light variant derived from the dark mock: same structure, series colours darkened to keep 4.5:1 on white. */
val LightOps = OpsColors(
    background = Color(0xFFF4F5F5), panel = Color(0xFFFFFFFF), border = Color(0xFFD8DBDF), controlBorder = Color(0xFFC4C8CD),
    chipActive = Color(0xFFECEEF0), text = Color(0xFF24292E), textStrong = Color(0xFF111217), muted = Color(0xFF5A6068),
    link = Color(0xFF1F5FD0), green = Color(0xFF2B7A2B), yellow = Color(0xFF7A6200), blue = Color(0xFF2A63C4),
    red = Color(0xFFC4162A), orange = Color(0xFFA85200), stop = Color(0xFFD10E5C), onStop = Color(0xFFFFFFFF),
    onAccent = Color(0xFFFFFFFF),
)

/** Series colours in a fixed order: they differ in hue and lightness, and every legend also names its series. */
val OpsColors.palette: List<Color> get() = listOf(green, blue, yellow, orange, red, link, muted)

val LocalOps = staticCompositionLocalOf { DarkOps }

/** Shortcut: `Ops.colors.panel`. */
object Ops {
    val colors: OpsColors @Composable get() = LocalOps.current
}

private fun scheme(o: OpsColors, dark: Boolean) = run {
    if (dark) darkColorScheme(
        primary = o.green, onPrimary = o.onAccent, background = o.background, onBackground = o.text,
        surface = o.panel, onSurface = o.text, surfaceVariant = o.chipActive, onSurfaceVariant = o.muted,
        outline = o.controlBorder, outlineVariant = o.border, error = o.red,
        secondaryContainer = o.chipActive, onSecondaryContainer = o.textStrong,
    ) else lightColorScheme(
        primary = o.green, onPrimary = o.onAccent, background = o.background, onBackground = o.text,
        surface = o.panel, onSurface = o.text, surfaceVariant = o.chipActive, onSurfaceVariant = o.muted,
        outline = o.controlBorder, outlineVariant = o.border, error = o.red,
        secondaryContainer = o.chipActive, onSecondaryContainer = o.textStrong,
    )
}

private val OpsShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(2.dp), medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(2.dp), extraLarge = RoundedCornerShape(2.dp),
)

/** Whether this choice shows the dark theme right now. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** App-wide theme; [mode] is the user's choice, SYSTEM follows the device. */
@Composable
fun AppTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = mode.isDark()
    val ops = if (dark) DarkOps else LightOps
    CompositionLocalProvider(LocalOps provides ops) {
        MaterialTheme(colorScheme = scheme(ops, dark), shapes = OpsShapes, content = content)
    }
}
