package cerberus.desktop.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import cerberus.core.quarantine.QuarantineItem
import cerberus.desktop.Controller
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Divider
import cerberus.ui.components.EmptyState
import cerberus.ui.components.Glyph
import cerberus.ui.components.IconAction
import cerberus.ui.components.ListRow
import cerberus.ui.components.Panel
import cerberus.ui.theme.Cerberus
import java.io.File

@Composable
fun QuarantineScreen(controller: Controller) {
    val items by controller.quarantine.collectAsState()
    var restoring by remember { mutableStateOf<QuarantineItem?>(null) }
    var deleting by remember { mutableStateOf<List<QuarantineItem>?>(null) }

    Page(
        "Quarentena", "Arquivos lacrados aqui não podem ser abertos nem executados. Restaure se foi um engano.",
        actions = if (items.size > 1) ({ CerberusButton("Apagar tudo", { deleting = items }, glyph = Glyph.TRASH) }) else null,
    ) {
        if (items.isEmpty()) {
            Panel { EmptyState(Glyph.AMPHORA, "A ânfora está vazia", "Quando o Cerberus isolar um arquivo perigoso, ele aparece aqui.") }
        } else Panel(padding = PaddingValues(horizontal = 20.dp, vertical = 6.dp)) {
            items.forEachIndexed { i, item ->
                if (i > 0) Divider()
                ListRow(
                    File(item.originalPath).name,
                    subtitle = "${item.threatName}, ${Format.size(item.size)}, ${Format.moment(item.quarantinedAt)}",
                    path = item.originalPath,
                    leading = { Glyph(Glyph.AMPHORA, size = 24.dp, tint = Cerberus.colors.accentText) },
                ) {
                    CerberusButton("Restaurar", { restoring = item }, kind = ButtonKind.QUIET)
                    IconAction(Glyph.TRASH, "Apagar ${File(item.originalPath).name}", { deleting = listOf(item) })
                }
            }
        }
    }

    restoring?.let { item ->
        Confirm(
            "Restaurar ${File(item.originalPath).name}?",
            "O arquivo foi identificado como ${item.threatName}. Ele volta para a pasta de origem e o Cerberus passa a confiar nele. Só continue se você sabe de onde ele veio.",
            "Restaurar", { controller.restore(item) }, { restoring = null },
        )
    }
    deleting?.let { list ->
        Confirm(
            if (list.size == 1) "Apagar ${File(list.first().originalPath).name}?" else "Apagar ${list.size} arquivos?",
            "Eles são apagados de vez e não dá para recuperar.".let { if (list.size == 1) "O arquivo é apagado de vez e não dá para recuperar." else it },
            "Apagar", { controller.deleteForever(list) }, { deleting = null },
        )
    }
}
