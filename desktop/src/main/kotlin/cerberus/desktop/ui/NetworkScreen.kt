package cerberus.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import cerberus.desktop.Controller
import cerberus.desktop.NetworkState
import cerberus.ui.Format
import cerberus.ui.components.Divider
import cerberus.ui.components.EmptyState
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.ListRow
import cerberus.ui.components.Notice
import cerberus.ui.components.Panel
import cerberus.ui.components.StatusText
import cerberus.ui.components.Toggle
import cerberus.ui.components.Tone
import cerberus.ui.theme.Cerberus
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun NetworkScreen(controller: Controller) {
    val net by controller.network.collectAsState()
    val busy by controller.firewallBusy.collectAsState()
    LaunchedEffect(Unit) { controller.followNetwork() }
    NetworkContent(net, busy, controller::setBlocked)
}

@Composable
internal fun NetworkContent(net: NetworkState, busy: String?, setBlocked: (File, Boolean) -> Unit) {
    Page("Rede", "Programas conversando com a internet agora. Desligue a chave para cortar o acesso; o Windows pede sua confirmação e a regra vale mesmo com o Cerberus fechado.") {
        if (net.loaded && !net.firewallOn) {
            Notice("O Firewall do Windows está desligado, então nenhum bloqueio funciona. Ligue em Segurança do Windows, Firewall e proteção de rede.", Tone.WARNING)
        }
        val talking = net.traffic.filter { it.program.path.lowercase() !in net.blocked }
        if (net.blocked.isNotEmpty()) {
            Heading("Sem acesso à rede")
            Panel(padding = PaddingValues(horizontal = 20.dp, vertical = 6.dp)) {
                net.blocked.sorted().forEachIndexed { i, path ->
                    if (i > 0) Divider()
                    val file = File(path)
                    ProgramRow(file, if (file.isFile) null else "O programa não existe mais", allowed = false, busy = busy == path) { setBlocked(file, false) }
                }
            }
        }
        Heading("Conectados agora", Modifier.padding(top = 4.dp))
        if (net.loaded && talking.isEmpty()) {
            Panel { EmptyState(Glyph.GATE, "Nenhuma conexão no momento", "Os programas aparecem aqui assim que acessam a internet.") }
        } else Panel(padding = PaddingValues(horizontal = 20.dp, vertical = 6.dp)) {
            talking.forEachIndexed { i, t ->
                if (i > 0) Divider()
                val where = t.remotes.take(2).joinToString(", ") + if (t.remotes.size > 2) " e mais ${t.remotes.size - 2}" else ""
                Column {
                    ProgramRow(t.program, "${Format.plural(t.connections, "conexão", "conexões")}: $where", allowed = true, busy = busy == t.program.path.lowercase()) { setBlocked(t.program, true) }
                    t.reported.forEach { (ip, why) -> StatusText("$ip. $why", Tone.DANGER, Modifier.padding(start = 42.dp, bottom = 10.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ProgramRow(program: File, detail: String?, allowed: Boolean, busy: Boolean, onToggle: () -> Unit) {
    val icon by produceState<ImageBitmap?>(null, program.path) { value = withContext(Dispatchers.IO) { ProgramIcons.of(program) } }
    ListRow(
        program.nameWithoutExtension, subtitle = detail, path = program.path,
        leading = { icon?.let { Image(it, null, Modifier.size(28.dp)) } ?: Glyph(Glyph.APPS, size = 28.dp, tint = Cerberus.colors.muted) },
    ) {
        if (busy) {
            Text("Aguardando o Windows", style = Cerberus.type.small, color = Cerberus.colors.muted)
            CircularProgressIndicator(Modifier.size(20.dp), Cerberus.colors.accent, 2.dp)
        } else Toggle(allowed, { onToggle() }, "Acesso à rede de ${program.nameWithoutExtension}")
    }
}
