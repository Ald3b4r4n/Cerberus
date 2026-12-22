package cerberus.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cerberus.core.scan.ScanProgress
import cerberus.core.scan.Threat
import cerberus.core.scan.Verdict
import cerberus.desktop.Controller
import cerberus.desktop.ScanKind
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Divider
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.ListRow
import cerberus.ui.components.Notice
import cerberus.ui.components.Panel
import cerberus.ui.components.PanelShape
import cerberus.ui.components.StatusText
import cerberus.ui.components.Tone
import cerberus.ui.theme.Cerberus
import java.awt.datatransfer.DataFlavor
import java.io.File

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ScanScreen(controller: Controller) {
    val scan by controller.scan.collectAsState()
    val pending by controller.pending.collectAsState()
    var dragging by remember { mutableStateOf(false) }
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { dragging = true }
            override fun onExited(event: DragAndDropEvent) { dragging = false }
            override fun onEnded(event: DragAndDropEvent) { dragging = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val files = runCatching { (event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>() }.getOrDefault(emptyList())
                if (files.isEmpty()) return false
                controller.startScan(files)
                return true
            }
        }
    }

    Page("Analisar", "Escolha o que o Cerberus deve verificar. A análise só lê os arquivos; nada é apagado sem a sua decisão.") {
        if (pending.isNotEmpty()) Threats(pending, controller)

        if (scan.running) {
            Panel {
                ScanStatus(scan)
                Row(Modifier.padding(top = 14.dp)) { CerberusButton("Parar análise", controller::cancelScan, glyph = Glyph.STOP) }
            }
        } else {
            if (scan.finishedAt != null) Result(scan)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Option(ScanKind.QUICK.title, ScanKind.QUICK.text, "Começar", ButtonKind.PRIMARY) { controller.startScan(ScanKind.QUICK) }
                Option(ScanKind.FULL.title, ScanKind.FULL.text, "Começar") { controller.startScan(ScanKind.FULL) }
                Option(
                    "Escolher", "Uma pasta ou unidade USB. Você também pode arrastar arquivos e soltar aqui.", "Escolher pasta",
                    modifier = Modifier.dragAndDropTarget({ it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }, target)
                        .border(2.dp, if (dragging) Cerberus.colors.accent else Color.Transparent, PanelShape),
                ) { controller.pickFolder("Escolha a pasta que o Cerberus deve analisar") { controller.startScan(listOf(it)) } }
            }
        }
    }
}

@Composable
private fun RowScope.Option(title: String, text: String, action: String, kind: ButtonKind = ButtonKind.SECONDARY, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Panel(modifier.weight(1f).fillMaxHeight()) {
        Heading(title)
        Text(text, Modifier.padding(top = 8.dp, bottom = 16.dp), style = Cerberus.type.small, color = Cerberus.colors.muted)
        Spacer(Modifier.weight(1f))
        CerberusButton(action, onClick, kind = kind)
    }
}

@Composable
private fun Result(scan: ScanProgress) {
    var details by remember(scan.finishedAt) { mutableStateOf(false) }
    val files = Format.plural(scan.scanned, "arquivo", "arquivos")
    val time = Format.duration((scan.finishedAt ?: scan.startedAt) - scan.startedAt)
    val (text, tone) = when {
        scan.cancelled -> "Análise interrompida depois de $files. O restante não foi verificado." to Tone.WARNING
        scan.scanned == 0L -> "Não havia nenhum arquivo para analisar aí." to Tone.NEUTRAL
        scan.threats.isEmpty() -> "Nenhuma ameaça em $files (${Format.size(scan.bytes)}, $time)." to Tone.SAFE
        else -> "${Format.plural(scan.threats.size, "ameaça", "ameaças")} em $files ($time)." to Tone.DANGER
    }
    Notice(text, tone)
    if (scan.skippedCount > 0) {
        Panel(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 6.dp)) {
            ListRow(
                Format.plural(scan.skippedCount, "item não pôde ser analisado", "itens não puderam ser analisados"),
                subtitle = "Em geral são arquivos em uso, protegidos pelo Windows, com senha ou que só existem na nuvem.",
            ) { CerberusButton(if (details) "Ocultar" else "Ver lista", { details = !details }, kind = ButtonKind.QUIET) }
            if (details) Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                scan.skipped.take(60).forEach { Text("${it.reason}: ${it.path}", style = Cerberus.type.mono, color = Cerberus.colors.muted) }
                if (scan.skippedCount > 60) Text("e mais ${Format.count(scan.skippedCount - 60)}", style = Cerberus.type.small, color = Cerberus.colors.muted)
            }
        }
    }
}

@Composable
private fun Threats(threats: List<Threat>, controller: Controller) {
    val signatures by controller.signatures.collectAsState()
    val startup by controller.startup.collectAsState()
    val malicious = threats.filter { it.verdict == Verdict.MALICIOUS }
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Heading("Esperando sua decisão")
            if (malicious.size > 1) CerberusButton("Isolar os ${malicious.size} perigosos", { controller.isolate(malicious) }, kind = ButtonKind.DANGER, glyph = Glyph.AMPHORA)
        }
        threats.sortedBy { it.verdict != Verdict.MALICIOUS }.forEachIndexed { i, t ->
            if (i > 0) Divider()
            val bad = t.verdict == Verdict.MALICIOUS
            Column {
                ListRow(
                    File(t.path.substringAfterLast(" › ")).name, path = t.path,
                    leading = { Glyph(Glyph.ALERT, size = 24.dp, tint = if (bad) Cerberus.colors.danger else Cerberus.colors.warning) },
                ) {
                    CerberusButton("Confiar", { controller.trust(t) }, kind = ButtonKind.QUIET)
                    CerberusButton("Isolar", { controller.isolate(listOf(t)) }, kind = if (bad) ButtonKind.DANGER else ButtonKind.SECONDARY, glyph = Glyph.AMPHORA)
                }
                val first = t.detections.first()
                Column(Modifier.padding(start = 38.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    StatusText(
                        if (bad) "Malicioso" else if (t.unwanted) "Programa indesejado: não é malware, mas convém saber que está aí" else "Suspeito: pode ser um programa legítimo",
                        if (bad) Tone.DANGER else Tone.WARNING,
                    )
                    Text("${first.layer.label}: ${t.name}", style = Cerberus.type.small, color = Cerberus.colors.muted)
                    first.detail?.let { Text(it, style = Cerberus.type.small, color = Cerberus.colors.muted) }
                    signatures[t.container?.lowercase()]?.let { Text(it.describe(), style = Cerberus.type.small, color = Cerberus.colors.muted) }
                    startup.items.filter { it.item.enabled && it.item.program.equals(t.container, true) }.forEach {
                        Text(
                            "Abre com o Windows (${it.item.source.label}: ${it.item.name})" + if (it.item.switchable) ". Isolar também desliga essa entrada." else "",
                            style = Cerberus.type.small, color = Cerberus.colors.text,
                        )
                    }
                }
            }
        }
    }
}
