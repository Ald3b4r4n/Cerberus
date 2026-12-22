package cerberus.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cerberus.ui.res.Res
import cerberus.ui.res.instrument_sans
import cerberus.ui.res.jetbrains_mono
import cerberus.ui.res.marcellus
import org.jetbrains.compose.resources.Font

@Immutable
data class Type(
    val hero: TextStyle,
    val title: TextStyle,
    val heading: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val small: TextStyle,
    val label: TextStyle,
    val mono: TextStyle,
    val number: TextStyle,
)

private val LocalPalette = staticCompositionLocalOf { Verniz }
private val LocalType = staticCompositionLocalOf<Type> { error("CerberusTheme ausente") }

object Cerberus {
    val colors: Palette @Composable get() = LocalPalette.current
    val type: Type @Composable get() = LocalType.current
}

@Composable
private fun type(): Type {
    @Composable
    fun sans(w: Int) = Font(Res.font.instrument_sans, FontWeight(w), FontStyle.Normal, FontVariation.Settings(FontVariation.weight(w)))
    val display = FontFamily(Font(Res.font.marcellus))
    val sans = FontFamily(sans(400), sans(500), sans(600))
    val mono = FontFamily(Font(Res.font.jetbrains_mono, FontWeight.Normal))
    return Type(
        hero = TextStyle(fontFamily = display, fontSize = 36.sp, lineHeight = 42.sp),
        title = TextStyle(fontFamily = display, fontSize = 28.sp, lineHeight = 34.sp),
        heading = TextStyle(fontFamily = display, fontSize = 20.sp, lineHeight = 26.sp),
        body = TextStyle(fontFamily = sans, fontSize = 15.sp, lineHeight = 22.sp),
        bodyStrong = TextStyle(fontFamily = sans, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        small = TextStyle(fontFamily = sans, fontSize = 13.sp, lineHeight = 18.sp),
        label = TextStyle(fontFamily = sans, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
        mono = TextStyle(fontFamily = mono, fontSize = 12.sp, lineHeight = 18.sp, letterSpacing = (-0.01).em),
        number = TextStyle(fontFamily = display, fontSize = 30.sp, lineHeight = 34.sp, fontFeatureSettings = "tnum"),
    )
}

@Composable
fun CerberusTheme(dark: Boolean, content: @Composable () -> Unit) {
    val p = if (dark) Verniz else FundoBranco
    val type = type()
    // O Material só serve de base para os componentes prontos (interruptor, diálogo, campo de texto).
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent,
        primaryContainer = p.raised, onPrimaryContainer = p.text,
        secondaryContainer = p.raised, onSecondaryContainer = p.text,
        background = p.background, onBackground = p.text,
        surface = p.background, onSurface = p.text,
        surfaceVariant = p.raised, onSurfaceVariant = p.muted,
        surfaceContainer = p.surface, surfaceContainerHigh = p.surface, surfaceContainerHighest = p.raised, surfaceContainerLow = p.surface,
        outline = p.outline, outlineVariant = p.outline,
        error = p.dangerFill, onError = p.onDanger,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalType provides type,
            LocalContentColor provides p.text,
            content = content,
        )
    }
}
