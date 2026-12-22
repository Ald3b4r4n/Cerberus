package cerberus.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cerberus.android.CerberusApp
import cerberus.ui.Format
import cerberus.ui.components.Divider
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.ListRow
import cerberus.ui.components.Panel
import cerberus.ui.components.Toggle
import cerberus.ui.theme.Cerberus

@Composable
fun NetworkTab(app: CerberusApp) {
    val state by app.apps.collectAsStateWithLifecycle()
    val blocked by app.blocked.collectAsStateWithLifecycle()
    val running by app.firewallRunning.collectAsStateWithLifecycle()
    val setFirewall = rememberFirewallSwitch(app)
    var showSystem by rememberSaveable { mutableStateOf(false) }
    // A ordem não muda enquanto a pessoa toca nas chaves; os já bloqueados sobem na próxima visita.
    val first = remember { blocked }
    val list = remember(state.apps, showSystem) {
        state.apps.filter { it.usesInternet && (showSystem || !it.system || it.packageName in first) }
            .sortedWith(compareByDescending<cerberus.android.apps.InspectedApp> { it.packageName in first }.thenBy { it.label.lowercase() })
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item { TabTitle("Rede", "Desligue a chave de um app para cortar a internet dele, no Wi-Fi e nos dados móveis.") }
        item {
            Panel(Modifier.padding(vertical = 12.dp), PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
                ListRow(
                    if (running) "Firewall ligado" else "Firewall desligado",
                    subtitle = when {
                        running -> Format.plural(blocked.size, "app sem internet", "apps sem internet")
                        blocked.isEmpty() -> "Liga sozinho quando você cortar o primeiro app"
                        else -> "${Format.plural(blocked.size, "app escolhido volta", "apps escolhidos voltam")} a ficar sem internet ao ligar"
                    },
                    leading = { Glyph(Glyph.GATE, size = 24.dp, tint = if (running) Cerberus.colors.accentText else Cerberus.colors.muted) },
                ) { Toggle(running, setFirewall, "Firewall", enabled = running || blocked.isNotEmpty()) }
                Divider()
                ListRow("Como funciona", subtitle = "O Android só aceita uma VPN por vez. O Cerberus usa esse espaço para descartar o tráfego dos apps escolhidos, sem ler nada.")
            }
        }
        item {
            Heading("Quem pode acessar", Modifier.padding(top = 8.dp))
            ListRow("Mostrar apps do sistema", onClick = { showSystem = !showSystem }) { Toggle(showSystem, { showSystem = it }, "Mostrar apps do sistema") }
            Divider()
        }
        items(list, key = { it.packageName }) { a ->
            Column {
                val allowed = a.packageName !in blocked
                ListRow(a.label, subtitle = if (allowed) null else if (running) "Sem internet" else "Bloqueado quando o firewall ligar", leading = { AppIcon(a.packageName) }) {
                    Toggle(allowed, {
                        val firstChoice = blocked.isEmpty()
                        app.setBlocked(a.packageName, !it)
                        // Quem corta o primeiro app quer que valha já; depois disso a chave geral manda.
                        if (!it && firstChoice) setFirewall(true)
                    }, "Internet para ${a.label}")
                }
                Divider()
            }
        }
    }
}
