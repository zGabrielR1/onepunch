package app.onepunch.ui

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.onepunch.R

/** Only plates are saturated, so a colour on screen always means kilograms. */
object Palette {
    // Same values as contract/design.json; LookTest compares them.
    val ground = Color(0xFF16181B)
    val raised = Color(0xFF1F2226)
    val current = Color(0xFF2A2E34)
    val line = Color(0xFF3A3F46)
    val steel = Color(0xFF8D9094)
    val muted = Color(0xFFB0B1AD)
    val chalk = Color(0xFFF1EFE8)
    val ink = Color(0xFF16181B)
}

/** Archivo in one file: narrow and heavy for titles and figures, normal for reading. */
object Type {
    val body = style(16, 400, line = 1.45)
    val strong = style(16, 650, line = 1.3)
    val small = style(15, 400, line = 1.4)
    val smallStrong = style(15, 600, line = 1.4)
    val button = style(16, 650, line = 1.2)
    val action = style(18, 650, line = 1.2)
    val tab = style(14, 550, width = 90, line = 1.2)
    val brand = style(22, 800, width = 78, line = 1.2)

    val h1 = style(28, 750, width = 86, line = 1.12)
    val h2 = style(20, 700, width = 92, line = 1.2)
    val h3 = style(16, 650, line = 1.3)
    val next = style(36, 750, width = 80, line = 1.05)
    val exercise = style(28, 750, width = 84, line = 1.1)

    val fact = style(26, 700, width = 78, line = 1.15).digits
    val clock = style(34, 750, width = 76, line = 1.1).digits
    /** Its size follows the space it has, see Stepper. */
    val figure = style(76, 700, width = 70, line = 1.0).digits

    @OptIn(ExperimentalTextApi::class)
    private fun style(size: Int, weight: Int, width: Int = 100, line: Double): TextStyle {
        val variation = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width.toFloat()))
        return TextStyle(
            fontFamily = FontFamily(Font(R.font.archivo, FontWeight(weight), variationSettings = variation)),
            fontWeight = FontWeight(weight),
            fontSize = size.sp,
            lineHeight = line.em,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
    }
}

/** Figures of equal width, so numbers line up and a clock does not wobble. */
val TextStyle.digits: TextStyle get() = copy(fontFeatureSettings = "tnum")

private val colors = with(Palette) {
    darkColorScheme(
        primary = chalk, onPrimary = ink, primaryContainer = current, onPrimaryContainer = chalk,
        secondary = chalk, onSecondary = ink, secondaryContainer = current, onSecondaryContainer = chalk,
        background = ground, onBackground = chalk,
        surface = ground, onSurface = chalk, surfaceVariant = raised, onSurfaceVariant = muted,
        surfaceContainerLowest = ground, surfaceContainerLow = raised, surfaceContainer = current,
        surfaceContainerHigh = current, surfaceContainerHighest = current,
        outline = steel, outlineVariant = line, error = chalk, onError = ink,
    )
}

@Composable
fun Look(content: @Composable () -> Unit) = MaterialTheme(colors) {
    CompositionLocalProvider(
        LocalContentColor provides Palette.chalk,
        LocalTextStyle provides Type.body,
        LocalTextSelectionColors provides TextSelectionColors(Palette.chalk, Palette.steel.copy(alpha = 0.5f)),
        content = content,
    )
}
