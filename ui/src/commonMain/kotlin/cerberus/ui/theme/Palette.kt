package cerberus.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Cores tiradas da cerâmica grega: verniz negro, terracota, engobe creme.
 * O tema claro segue os vasos de fundo branco, com figura escura sobre creme.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val raised: Color,
    val outline: Color,
    val text: Color,
    val muted: Color,
    /** Terracota: marca e ação principal. */
    val accent: Color,
    val onAccent: Color,
    /** Terracota legível como texto sobre o fundo. */
    val accentText: Color,
    val safe: Color,
    val warning: Color,
    /** Vermelho legível como texto e ícone. */
    val danger: Color,
    /** Vermelho de preenchimento: botões de perigo e o emblema em alarme. */
    val dangerFill: Color,
    val onDanger: Color,
    /** Cabeça dormindo no emblema. */
    val asleep: Color,
    val eye: Color,
)

val Verniz = Palette(
    dark = true,
    background = Color(0xFF14100E),
    surface = Color(0xFF1E1815),
    raised = Color(0xFF2A211C),
    outline = Color(0xFF41342C),
    text = Color(0xFFF3E3CC),
    muted = Color(0xFFB9A48F),
    accent = Color(0xFFE0703A),
    onAccent = Color(0xFF14100E),
    accentText = Color(0xFFF08A55),
    safe = Color(0xFFAABD6A),
    warning = Color(0xFFEBB44E),
    danger = Color(0xFFFF7D83),
    dangerFill = Color(0xFFC2263C),
    onDanger = Color(0xFFFFF1E6),
    asleep = Color(0xFF4A3A31),
    eye = Color(0xFFFFE9C7),
)

val FundoBranco = Palette(
    dark = false,
    background = Color(0xFFF7EEDF),
    surface = Color(0xFFFFF9EF),
    raised = Color(0xFFEFE2CD),
    outline = Color(0xFFD8C5AA),
    text = Color(0xFF231A15),
    muted = Color(0xFF6E5B4C),
    accent = Color(0xFFD5622C),
    onAccent = Color(0xFF1A0F09),
    accentText = Color(0xFFA2431A),
    safe = Color(0xFF55691F),
    warning = Color(0xFF8A5A00),
    danger = Color(0xFFB3172E),
    dangerFill = Color(0xFFB3172E),
    onDanger = Color(0xFFFFF4F2),
    asleep = Color(0xFFCDB79B),
    eye = Color(0xFFFFF3DD),
)
