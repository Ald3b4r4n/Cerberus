package cerberus.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cerberus.desktop.Controller
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.ControlShape
import cerberus.ui.components.Glyph
import cerberus.ui.components.PanelShape
import cerberus.ui.emblem.EmblemMark
import cerberus.ui.theme.Cerberus
import kotlinx.coroutines.delay

enum class Screen(val label: String, val glyph: Glyph) {
    GUARD("Guarda", Glyph.GUARD),
    SCAN("Analisar", Glyph.SCAN),
    QUARANTINE("Quarentena", Glyph.AMPHORA),
    STARTUP("Inicialização", Glyph.POWER),
    NETWORK("Rede", Glyph.GATE),
    ENGINES("Motores", Glyph.ENGINE),
    SETTINGS("Ajustes", Glyph.SETTINGS),
    ABOUT("Sobre", Glyph.INFO),
}

@Composable
fun AppShell(controller: Controller, screen: Screen, onNavigate: (Screen) -> Unit) {
    val c = Cerberus.colors
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { controller.messages.collect { message = it } }
    LaunchedEffect(message) { if (message != null) { delay(4500); message = null } }

    Box(Modifier.fillMaxSize().background(c.background)) {
        Row(Modifier.fillMaxSize()) {
            Sidebar(controller, screen, onNavigate)
            Crossfade(screen, Modifier.weight(1f).fillMaxHeight(), tween(180)) { current ->
                when (current) {
                    Screen.GUARD -> GuardScreen(controller, onNavigate)
                    Screen.SCAN -> ScanScreen(controller)
                    Screen.QUARANTINE -> QuarantineScreen(controller)
                    Screen.STARTUP -> StartupScreen(controller)
                    Screen.NETWORK -> NetworkScreen(controller)
                    Screen.ENGINES -> EnginesScreen(controller)
                    Screen.SETTINGS -> SettingsScreen(controller)
                    Screen.ABOUT -> AboutScreen(controller)
                }
            }
        }
        Toast(message, Modifier.align(Alignment.BottomCenter).padding(start = 220.dp, bottom = 24.dp))
    }
}

@Composable
private fun Toast(text: String?, modifier: Modifier) {
    var last by remember { mutableStateOf("") }
    if (text != null) last = text
    AnimatedVisibility(text != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
        Text(
            last,
            Modifier.widthIn(max = 560.dp).clip(ControlShape).background(Cerberus.colors.text).padding(horizontal = 18.dp, vertical = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = Cerberus.colors.background, style = Cerberus.type.label,
        )
    }
}

@Composable
private fun Sidebar(controller: Controller, screen: Screen, onNavigate: (Screen) -> Unit) {
    val c = Cerberus.colors
    val pending by controller.pending.collectAsState()
    val quarantine by controller.quarantine.collectAsState()
    Column(Modifier.width(220.dp).fillMaxHeight().background(c.surface).padding(horizontal = 14.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(start = 10.dp, bottom = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            EmblemMark(Modifier.width(36.dp))
            Text("Cerberus", style = Cerberus.type.heading)
        }
        Screen.entries.forEach { item ->
            if (item == Screen.ENGINES) Spacer(Modifier.weight(1f))
            val badge = when (item) {
                Screen.SCAN -> pending.size
                Screen.QUARANTINE -> quarantine.size
                else -> 0
            }
            NavItem(item, item == screen, badge, item == Screen.SCAN) { onNavigate(item) }
        }
    }
}

@Composable
private fun NavItem(item: Screen, isSelected: Boolean, badge: Int, urgent: Boolean, onClick: () -> Unit) {
    val c = Cerberus.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val background by animateColorAsState(if (isSelected) c.raised else if (hovered) c.raised.copy(alpha = 0.5f) else Color.Transparent)
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(ControlShape).background(background)
            .then(if (focused) Modifier.border(2.dp, c.text, ControlShape) else Modifier)
            .clickable(source, null, role = Role.Tab, onClick = onClick).semantics { selected = isSelected }.padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(item.glyph, tint = if (isSelected) c.accentText else c.muted)
        Text(item.label, Modifier.weight(1f), style = Cerberus.type.label, color = if (isSelected) c.text else c.muted)
        if (badge > 0) {
            Text(
                badge.toString(),
                Modifier.clip(ControlShape).background(if (urgent) c.dangerFill else c.background).padding(horizontal = 8.dp, vertical = 2.dp),
                style = Cerberus.type.small, color = if (urgent) c.onDanger else c.muted,
            )
        }
    }
}

/** Página com título, rolagem e largura de leitura confortável. */
@Composable
fun Page(title: String?, subtitle: String? = null, actions: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 40.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 940.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (title != null) Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, Modifier.semantics { heading() }, style = Cerberus.type.title)
                        subtitle?.let { Text(it, Modifier.widthIn(max = 620.dp), style = Cerberus.type.body, color = Cerberus.colors.muted) }
                    }
                    actions?.invoke()
                }
                content()
            }
        }
        if (scroll.maxValue in 1..<Int.MAX_VALUE) VerticalScrollbar(
            rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(4.dp),
            style = defaultScrollbarStyle().copy(unhoverColor = Cerberus.colors.outline.copy(alpha = 0.5f), hoverColor = Cerberus.colors.outline),
        )
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit, kind: ButtonKind = ButtonKind.DANGER) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = PanelShape,
        containerColor = Cerberus.colors.surface,
        title = { Text(title, style = Cerberus.type.heading) },
        text = { Text(text, style = Cerberus.type.body, color = Cerberus.colors.muted) },
        confirmButton = { CerberusButton(action, { onConfirm(); onDismiss() }, kind = kind) },
        dismissButton = { CerberusButton("Cancelar", onDismiss, kind = ButtonKind.QUIET) },
    )
}
