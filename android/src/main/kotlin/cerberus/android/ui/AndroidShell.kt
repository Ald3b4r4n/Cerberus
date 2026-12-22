package cerberus.android.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cerberus.android.CerberusApp
import cerberus.ui.components.ControlShape
import cerberus.ui.components.Glyph
import cerberus.ui.theme.Cerberus

enum class Tab(val label: String, val glyph: Glyph) {
    GUARD("Guarda", Glyph.GUARD), APPS("Apps", Glyph.APPS), FILES("Arquivos", Glyph.FILE), NETWORK("Rede", Glyph.GATE)
}

@Composable
fun AndroidShell(app: CerberusApp, tab: Tab, onTab: (Tab) -> Unit, openedApp: String?, onOpenApp: (String?) -> Unit) {
    val c = Cerberus.colors
    val state by app.apps.collectAsStateWithLifecycle()
    val trusted by app.trusted.collectAsStateWithLifecycle()
    var about by rememberSaveable { mutableStateOf(false) }
    val alerts = remember(state, trusted) { app.needsAttention(state).size }
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) {
        Crossfade(tab, Modifier.weight(1f).fillMaxWidth()) { current ->
            when (current) {
                Tab.GUARD -> GuardTab(app, onTab) { about = true }
                Tab.APPS -> AppsTab(app, onOpenApp)
                Tab.FILES -> FilesTab(app)
                Tab.NETWORK -> NetworkTab(app)
            }
        }
        Row(
            Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Tab.entries.forEach { item ->
                val on = item == tab
                Column(
                    Modifier.weight(1f).height(56.dp).clip(ControlShape).background(if (on) c.raised else c.surface)
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onTab(item) }.semantics { selected = on },
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Glyph(item.glyph, tint = if (on) c.accentText else c.muted)
                        if (item == Tab.APPS && alerts > 0) Text(
                            alerts.toString(), Modifier.padding(start = 21.dp).clip(ControlShape).background(c.dangerFill).padding(horizontal = 5.dp),
                            style = Cerberus.type.small, color = c.onDanger,
                        )
                    }
                    Text(item.label, style = Cerberus.type.small, color = if (on) c.text else c.muted)
                }
            }
        }
    }
    if (about) Box(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) { AboutTab(app) { about = false } }
    openedApp?.let { name -> state.apps.firstOrNull { it.packageName == name }?.let { AppSheet(app, it, state.threats[name]) { onOpenApp(null) } } }
}

@Composable
fun TabTitle(title: String, text: String?) {
    Column(Modifier.padding(top = 20.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.semantics { heading() }, style = Cerberus.type.title)
        text?.let { Text(it, style = Cerberus.type.body, color = Cerberus.colors.muted) }
    }
}
