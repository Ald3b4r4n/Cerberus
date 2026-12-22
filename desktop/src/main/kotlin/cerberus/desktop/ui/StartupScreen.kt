package cerberus.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import cerberus.core.startup.Signature
import cerberus.core.startup.StartupReview
import cerberus.core.startup.StartupSource
import cerberus.core.startup.Trust
import cerberus.desktop.Controller
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Divider
import cerberus.ui.components.EmptyState
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.ListRow
import cerberus.ui.components.Panel
import cerberus.ui.components.StatusText
import cerberus.ui.components.Toggle
import cerberus.ui.components.Tone
import cerberus.ui.theme.Cerberus
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Rows = PaddingValues(horizontal = 20.dp, vertical = 6.dp)

fun Signature.describe(): String = when (trust) {
    Trust.VALID -> if (system) "Peça do Windows" else "Assinado por ${signer ?: "um fabricante conhecido pelo Windows"}"
    Trust.UNSIGNED -> "Sem assinatura digital"
    Trust.TAMPERED -> "Assinatura digital não confere"
    Trust.UNKNOWN -> "Assinatura digital não verificada"
}

/** Itens que chamam atenção e que o usuário ainda não reconheceu. */
fun List<StartupReview>.unusual(known: Set<String>) = filter { it.needsAttention && it.item.key !in known }

@Composable
fun StartupScreen(controller: Controller) {
    val state by controller.startup.collectAsState()
    val settings by controller.settings.collectAsState()
    var showRoutine by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!state.loaded) controller.refreshStartup() }

    Page(
        "Inicialização", "Tudo que abre sozinho com o Windows. É aqui que um programa malicioso se instala para continuar no computador.",
        actions = { CerberusButton("Atualizar", controller::refreshStartup, glyph = Glyph.REFRESH, busy = state.loading) },
    ) {
        if (!state.loaded) {
            Panel { EmptyState(Glyph.POWER, "Lendo a inicialização", "O Cerberus confere a assinatura digital de cada programa. Leva alguns segundos.") }
            return@Page
        }
        val unusual = state.items.unusual(settings.knownStartup)
        val rest = state.items - unusual.toSet()
        val programs = rest.filter { it.item.source == StartupSource.RUN || it.item.source == StartupSource.FOLDER }
        val (routine, background) = (rest - programs.toSet()).partition { it.routine }

        if (unusual.isNotEmpty()) {
            Heading("Vale conferir")
            Items(unusual, controller, alert = true)
        } else StatusText("Nada incomum em ${Format.plural(state.items.size, "item", "itens")}", Tone.SAFE)

        if (programs.isNotEmpty()) {
            Heading("Programas", Modifier.padding(top = 4.dp))
            Items(programs, controller)
        }
        if (background.isNotEmpty()) {
            Heading("Serviços e tarefas de outros fabricantes", Modifier.padding(top = 4.dp))
            Items(background, controller)
        }
        if (routine.isNotEmpty()) {
            Panel(padding = Rows) {
                ListRow(Format.plural(routine.size, "peça da Microsoft", "peças da Microsoft"), subtitle = "Assinatura conferida e nada fora do comum") {
                    CerberusButton(if (showRoutine) "Ocultar" else "Ver lista", { showRoutine = !showRoutine }, kind = ButtonKind.QUIET)
                }
                if (showRoutine) routine.sortedBy { it.item.name.lowercase() }.forEach {
                    Divider()
                    ListRow(it.item.name, subtitle = it.item.source.label, path = it.item.program)
                }
            }
        }
        Row { CerberusButton("Abrir a inicialização do Windows", controller::openWindowsStartup, kind = ButtonKind.QUIET, glyph = Glyph.EXTERNAL) }
    }
}

@Composable
private fun Items(items: List<StartupReview>, controller: Controller, alert: Boolean = false) = Panel(padding = Rows) {
    items.sortedWith(compareBy({ !it.item.switchable }, { it.item.name.lowercase() })).forEachIndexed { i, review ->
        if (i > 0) Divider()
        val item = review.item
        Column {
            ListRow(
                item.name,
                subtitle = item.source.label + ". " + (if (item.exists) review.signature.describe() else "O programa não existe mais").removeSuffix(".") + ".",
                path = listOfNotNull(item.program, item.arguments.ifEmpty { null }).joinToString(" "),
                leading = { if (alert) Glyph(Glyph.ALERT, size = 28.dp, tint = Cerberus.colors.warning) else ProgramIcon(item.program) },
            ) {
                if (alert) CerberusButton("Reconheço", { controller.recognizeStartup(review) }, kind = ButtonKind.QUIET)
                if (item.switchable) Toggle(item.enabled, { controller.setStartup(review, it) }, "${item.name} abre com o Windows")
            }
            if (alert) Column(Modifier.padding(start = 42.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                review.reasons.forEach { StatusText(it, Tone.WARNING) }
                if (!item.switchable) Text("Só um administrador pode desligar este item, pelo próprio Windows.", style = Cerberus.type.small, color = Cerberus.colors.muted)
            }
        }
    }
}

@Composable
private fun ProgramIcon(path: String?) {
    val icon by produceState<ImageBitmap?>(null, path) { value = path?.let { withContext(Dispatchers.IO) { File(it).takeIf(File::isFile)?.let(ProgramIcons::of) } } }
    icon?.let { Image(it, null, Modifier.size(28.dp)) } ?: Glyph(Glyph.APPS, size = 28.dp, tint = Cerberus.colors.muted)
}
