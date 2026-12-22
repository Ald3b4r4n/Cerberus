package cerberus.desktop.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import cerberus.desktop.AppDirs
import cerberus.desktop.Controller
import cerberus.desktop.ScanSchedule
import cerberus.desktop.ThemeChoice
import cerberus.desktop.WindowsShell
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Divider
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.IconAction
import cerberus.ui.components.ListRow
import cerberus.ui.components.Notice
import cerberus.ui.components.Panel
import cerberus.ui.components.Toggle
import cerberus.ui.components.Tone
import cerberus.ui.theme.Cerberus
import java.awt.Desktop
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Rows = PaddingValues(horizontal = 20.dp, vertical = 6.dp)

@Composable
fun SettingsScreen(controller: Controller) {
    val s by controller.settings.collectAsState()
    var startup by remember { mutableStateOf(WindowsShell.startsWithWindows) }
    val used by produceState<Long?>(null) { value = withContext(Dispatchers.IO) { controller.dataDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } } }
    val folders = s.watchFolders?.map(::File) ?: controller.defaultFolders
    val excluded = s.excludedFolders.map(::File)

    Page("Ajustes") {
        Notice("Mantenha o Microsoft Defender ligado. O Cerberus é uma segunda opinião: ele analisa arquivos depois de gravados e não impede que um programa abra.", Tone.NEUTRAL)

        Heading("Proteção")
        Panel(padding = Rows) {
            ListRow("Isolar ameaças sozinho", subtitle = "Vale para arquivos novos nas pastas vigiadas. Os apenas suspeitos sempre esperam sua decisão.") {
                Toggle(s.autoQuarantine, { on -> controller.change { it.copy(autoQuarantine = on) } }, "Isolar ameaças sozinho")
            }
            Divider()
            ListRow("Avisar sobre programas indesejados", subtitle = "Barras de busca, ativadores e ferramentas de invasão. Não são malware, mas costumam vir junto com ele.") {
                Toggle(s.warnUnwanted, { on -> controller.change { it.copy(warnUnwanted = on) } }, "Avisar sobre programas indesejados")
            }
            Divider()
            ListRow("Análise rápida automática", subtitle = "Roda quando o Cerberus está aberto, mesmo na bandeja") {
                ScanSchedule.entries.forEach { t ->
                    CerberusButton(t.label, { controller.change { it.copy(schedule = t) } }, kind = if (s.schedule == t) ButtonKind.SECONDARY else ButtonKind.QUIET)
                }
            }
            Divider()
            ListRow("Arquivos-isca", subtitle = "Cria dois documentos ocultos em cada pasta vigiada. Se algum programa mexer neles, o Cerberus avisa na hora: é assim que um sequestro de arquivos começa.") {
                Toggle(s.decoys, controller::setDecoys, "Arquivos-isca", enabled = s.watchEnabled)
            }
            Divider()
            ListRow("Pastas vigiadas", subtitle = if (folders.isEmpty()) "Nenhuma" else null) {
                CerberusButton("Adicionar pasta", {
                    controller.pickFolder("Escolha a pasta que o Cerberus deve vigiar") { controller.setWatchFolders(folders + it) }
                }, kind = ButtonKind.QUIET)
            }
            folders.forEach { f ->
                ListRow(f.name.ifEmpty { f.path }, path = f.path, leading = { Glyph(Glyph.FOLDER, tint = Cerberus.colors.muted) }) {
                    IconAction(Glyph.CLOSE, "Parar de vigiar ${f.name}", { controller.setWatchFolders(folders - f) })
                }
            }
        }

        Heading("Exceções")
        Panel(padding = Rows) {
            ListRow("Pastas que o Cerberus não analisa", subtitle = "Nada dentro delas é verificado nem vigiado") {
                CerberusButton("Adicionar pasta", {
                    controller.pickFolder("Escolha a pasta que o Cerberus deve pular") { controller.setExcludedFolders(excluded + it) }
                }, kind = ButtonKind.QUIET)
            }
            excluded.forEach { f ->
                ListRow(f.name.ifEmpty { f.path }, path = f.path, leading = { Glyph(Glyph.FOLDER, tint = Cerberus.colors.muted) }) {
                    IconAction(Glyph.CLOSE, "Voltar a analisar ${f.name}", { controller.setExcludedFolders(excluded - f) })
                }
            }
        }

        if (s.trusted.isNotEmpty()) {
            Heading("Arquivos em que você confia")
            Panel(padding = Rows) {
                s.trusted.entries.forEachIndexed { i, (sha, name) ->
                    if (i > 0) Divider()
                    ListRow(name, path = sha) { CerberusButton("Deixar de confiar", { controller.distrust(sha) }, kind = ButtonKind.QUIET) }
                }
            }
        }

        Heading("Programa")
        Panel(padding = Rows) {
            ListRow("Aparência") {
                ThemeChoice.entries.forEach { t ->
                    CerberusButton(t.label, { controller.change { it.copy(theme = t) } }, kind = if (s.theme == t) ButtonKind.SECONDARY else ButtonKind.QUIET)
                }
            }
            Divider()
            ListRow("Abrir com o Windows", subtitle = if (AppDirs.installedExe == null) "Disponível na versão instalada" else "Começa minimizado na bandeja, já vigiando as pastas") {
                Toggle(startup, { WindowsShell.startsWithWindows = it; startup = WindowsShell.startsWithWindows }, "Abrir com o Windows", enabled = AppDirs.installedExe != null)
            }
            Divider()
            ListRow("Continuar na bandeja ao fechar", subtitle = "A vigilância de pastas só funciona com o Cerberus aberto") {
                Toggle(s.closeToTray, { on -> controller.change { it.copy(closeToTray = on) } }, "Continuar na bandeja ao fechar")
            }
            Divider()
            ListRow("Dados do Cerberus", subtitle = used?.let { "${Format.size(it)} em disco" } ?: "Calculando", path = controller.dataDir.path) {
                CerberusButton("Abrir pasta", { runCatching { Desktop.getDesktop().open(controller.dataDir) } }, kind = ButtonKind.QUIET)
            }
        }
    }
}
