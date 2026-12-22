package cerberus.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cerberus.ui.theme.Cerberus

val PanelShape = RoundedCornerShape(14.dp)
val ControlShape = RoundedCornerShape(10.dp)

enum class ButtonKind { PRIMARY, SECONDARY, QUIET, DANGER }

@Composable
fun CerberusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.SECONDARY,
    glyph: Glyph? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val c = Cerberus.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val active = enabled && !busy
    val base = when (kind) {
        ButtonKind.PRIMARY -> c.accent
        ButtonKind.DANGER -> c.dangerFill
        ButtonKind.SECONDARY -> c.raised
        ButtonKind.QUIET -> Color.Transparent
    }
    val content = when (kind) {
        ButtonKind.PRIMARY -> c.onAccent
        ButtonKind.DANGER -> c.onDanger
        ButtonKind.SECONDARY -> c.text
        ButtonKind.QUIET -> c.accentText
    }
    val overlay = when {
        !active -> 0f
        pressed -> 0.16f
        hovered -> 0.08f
        else -> 0f
    }
    val tint = if (c.dark || kind == ButtonKind.DANGER) Color.White else Color.Black
    val background by animateColorAsState(if (base == Color.Transparent) tint.copy(alpha = overlay) else tint.copy(alpha = overlay).compositeOver(base))
    Row(
        modifier
            .clip(ControlShape)
            .background(background.copy(alpha = if (enabled) background.alpha else background.alpha * 0.45f))
            .then(if (focused) Modifier.border(BorderStroke(2.dp, c.text), ControlShape) else Modifier)
            .clickable(source, indication = null, enabled = active, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = if (kind == ButtonKind.QUIET) 12.dp else 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (enabled) content else content.copy(alpha = 0.55f)
        when {
            busy -> CircularProgressIndicator(Modifier.size(17.dp), color, 2.dp)
            glyph != null -> Glyph(glyph, size = 18.dp, tint = color)
        }
        Text(text, style = Cerberus.type.label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun IconAction(glyph: Glyph, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Cerberus.colors.muted) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val c = Cerberus.colors
    Box(
        modifier.size(44.dp).clip(ControlShape)
            .background(if (hovered) c.raised else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, c.text, ControlShape) else Modifier)
            .clickable(source, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Glyph(glyph, tint = if (hovered) c.text else tint) }
}

@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, description: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Cerberus.colors
    Switch(
        checked, onChange, modifier.semantics { contentDescription = description }, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.onAccent, checkedTrackColor = c.accent, checkedBorderColor = c.accent,
            uncheckedThumbColor = c.muted, uncheckedTrackColor = c.background, uncheckedBorderColor = c.outline,
        ),
    )
}

@Composable
fun Panel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(20.dp), content: @Composable ColumnScope.() -> Unit) {
    val c = Cerberus.colors
    Column(modifier.fillMaxWidth().clip(PanelShape).background(c.surface).padding(padding), content = content)
}

/** Linha de lista com divisória embutida; o texto longo quebra em vez de empurrar a ação para fora. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    path: String? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Cerberus.colors
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(ControlShape).clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Cerberus.type.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = Cerberus.type.small, color = c.muted) }
            path?.let { Text(it, style = Cerberus.type.mono, color = c.muted, maxLines = 2, overflow = TextOverflow.MiddleEllipsis) }
        }
        trailing?.let { Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = it) }
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Cerberus.colors.outline.copy(alpha = 0.6f)))

enum class Tone { NEUTRAL, SAFE, WARNING, DANGER }

@Composable
fun Tone.color(): Color = when (this) {
    Tone.NEUTRAL -> Cerberus.colors.muted
    Tone.SAFE -> Cerberus.colors.safe
    Tone.WARNING -> Cerberus.colors.warning
    Tone.DANGER -> Cerberus.colors.danger
}

@Composable
fun StatusText(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val glyph = when (tone) {
        Tone.NEUTRAL -> Glyph.INFO
        Tone.SAFE -> Glyph.CHECK
        Tone.WARNING, Tone.DANGER -> Glyph.ALERT
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(glyph, size = 16.dp, tint = tone.color())
        Text(text, style = Cerberus.type.small, color = tone.color())
    }
}

/** Aviso com explicação e, quando dá para resolver, a ação ao lado. */
@Composable
fun Notice(text: String, tone: Tone, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val color = tone.color()
    Row(
        modifier.fillMaxWidth().clip(PanelShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(if (tone == Tone.NEUTRAL) Glyph.INFO else if (tone == Tone.SAFE) Glyph.CHECK else Glyph.ALERT, tint = color)
        Text(text, Modifier.weight(1f), style = Cerberus.type.body)
        action?.invoke()
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = Cerberus.type.heading)

@Composable
fun EmptyState(glyph: Glyph, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Glyph(glyph, size = 40.dp, tint = Cerberus.colors.accent)
        Heading(title, Modifier.padding(top = 6.dp))
        Text(text, Modifier.widthIn(max = 420.dp), style = Cerberus.type.body, color = Cerberus.colors.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        action?.let { Box(Modifier.padding(top = 8.dp)) { it() } }
    }
}

@Composable
fun WithContentColor(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)
