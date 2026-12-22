package cerberus.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cerberus.android.CerberusApp
import cerberus.core.scan.Verdict
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.MeanderProgress
import cerberus.ui.components.Notice
import cerberus.ui.components.Panel
import cerberus.ui.components.StatusText
import cerberus.ui.components.Tone
import cerberus.ui.theme.Cerberus

@Composable
fun FilesTab(app: CerberusApp) {
    val check by app.files.collectAsStateWithLifecycle()
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) app.checkFiles(it) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(app::checkFolder) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TabTitle("Arquivos", "Recebeu um APK por mensagem? Toque em compartilhar, escolha o Cerberus e veja o que o app poderia fazer antes de instalar.")
        val c = check
        if (c?.running == true) Panel {
            MeanderProgress(null)
            Text(Format.plural(c.checked, "arquivo analisado", "arquivos analisados"), Modifier.padding(top = 12.dp), style = Cerberus.type.bodyStrong)
            Text(c.current, Modifier.padding(bottom = 12.dp), style = Cerberus.type.mono, color = Cerberus.colors.muted, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            CerberusButton("Parar", app::cancelCheck, glyph = Glyph.STOP)
        } else {
            CerberusButton("Escolher arquivos", { pickFiles.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), ButtonKind.PRIMARY, Glyph.FILE)
            CerberusButton("Escolher uma pasta", { pickFolder.launch(null) }, Modifier.fillMaxWidth(), glyph = Glyph.FOLDER)
        }
        if (c != null && !c.running) {
            when {
                c.threats.any { it.verdict == Verdict.MALICIOUS } -> Notice(Format.plural(c.threats.count { it.verdict == Verdict.MALICIOUS }, "ameaça encontrada", "ameaças encontradas") + ". Apague pelo app de arquivos e não abra.", Tone.DANGER)
                c.threats.isNotEmpty() -> Notice(Format.plural(c.threats.size, "arquivo suspeito", "arquivos suspeitos") + ". Só abra se confiar em quem mandou.", Tone.WARNING)
                c.read == 0 -> Notice("Não consegui ler nenhum arquivo daí.", Tone.WARNING)
                c.packages.isEmpty() -> Notice("Nenhuma ameaça conhecida em ${Format.plural(c.read, "arquivo", "arquivos")}.", Tone.SAFE)
            }
            if (c.failed > 0 && c.read > 0) Notice(Format.plural(c.failed, "arquivo não pôde ser lido por completo", "arquivos não puderam ser lidos por completo") + ".", Tone.WARNING)
            c.threats.forEach { t ->
                Panel {
                    Heading(t.name)
                    StatusText("${if (t.verdict == Verdict.MALICIOUS) "Malicioso" else "Suspeito"}, segundo ${t.detections.first().layer.label}", if (t.verdict == Verdict.MALICIOUS) Tone.DANGER else Tone.WARNING, Modifier.padding(top = 6.dp))
                    Text(t.path, Modifier.padding(top = 6.dp), style = Cerberus.type.mono, color = Cerberus.colors.muted)
                    t.detections.first().detail?.let { Text(it, Modifier.padding(top = 6.dp), style = Cerberus.type.small, color = Cerberus.colors.muted) }
                }
            }
            c.packages.forEach { p ->
                Panel {
                    Heading(p.label)
                    Text(p.packageName, Modifier.padding(top = 4.dp, bottom = 12.dp), style = Cerberus.type.mono, color = Cerberus.colors.muted)
                    RiskDetails(p, null, trusted = false)
                }
            }
            CerberusButton("Limpar resultado", app::clearCheck, Modifier.padding(bottom = 24.dp), ButtonKind.QUIET)
        }
    }
}
