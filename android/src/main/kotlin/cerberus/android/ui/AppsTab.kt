package cerberus.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cerberus.android.CerberusApp
import cerberus.android.apps.InspectedApp
import cerberus.core.apps.RiskLevel
import cerberus.core.scan.Threat
import cerberus.core.scan.Verdict
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Divider
import cerberus.ui.components.EmptyState
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.ListRow
import cerberus.ui.components.StatusText
import cerberus.ui.components.Toggle
import cerberus.ui.components.Tone
import cerberus.ui.theme.Cerberus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppIcon(packageName: String, size: Dp = 40.dp) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    icon?.let { Image(it, null, Modifier.size(size)) } ?: Glyph(Glyph.APPS, size = size, tint = Cerberus.colors.muted)
}

fun RiskLevel.tone() = when (this) {
    RiskLevel.HIGH -> Tone.DANGER
    RiskLevel.ATTENTION -> Tone.WARNING
    RiskLevel.LOW -> Tone.SAFE
}

private fun Threat.tone() = if (verdict == Verdict.MALICIOUS) Tone.DANGER else Tone.WARNING

private fun summary(app: InspectedApp, threat: Threat?, trusted: Boolean) = when {
    trusted -> "Você confia neste app"
    threat != null -> threat.name
    app.report.level == RiskLevel.HIGH -> "Risco alto"
    app.report.level == RiskLevel.ATTENTION -> "Merece atenção"
    else -> "Nada fora do comum"
}

@Composable
fun AppsTab(app: CerberusApp, onOpen: (String) -> Unit) {
    val state by app.apps.collectAsStateWithLifecycle()
    val trusted by app.trusted.collectAsStateWithLifecycle()
    var showSystem by rememberSaveable { mutableStateOf(false) }
    val list = remember(state, trusted, showSystem) {
        state.apps.filter { showSystem || !it.system }.sortedWith(
            compareByDescending<InspectedApp> { (it.packageName in state.threats) && !app.isTrusted(it) }
                .thenByDescending { if (app.isTrusted(it)) 0 else it.report.score }.thenBy { it.label.lowercase() },
        )
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item { TabTitle("Apps", "Ordenados pelo risco: o que cada um pode fazer, de onde veio e quem assinou.") }
        item {
            ListRow("Mostrar apps do sistema", onClick = { showSystem = !showSystem }) { Toggle(showSystem, { showSystem = it }, "Mostrar apps do sistema") }
            Divider()
        }
        if (list.isEmpty() && state.progress == null) item { EmptyState(Glyph.APPS, "Nenhum app instalado por você", "Os apps que você instalar aparecem aqui já avaliados.") }
        items(list, key = { it.packageName }) { a ->
            Column(Modifier.animateItem()) {
                val threat = state.threats[a.packageName]
                val isTrusted = app.isTrusted(a)
                ListRow(a.label, subtitle = a.source, leading = { AppIcon(a.packageName) }, onClick = { onOpen(a.packageName) }) {
                    StatusText(summary(a, threat, isTrusted), if (isTrusted) Tone.NEUTRAL else threat?.tone() ?: a.report.level.tone())
                }
                Divider()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(app: CerberusApp, item: InspectedApp, threat: Threat?, onClose: () -> Unit) {
    val context = LocalContext.current
    val trusted by app.trusted.collectAsStateWithLifecycle()
    val isTrusted = remember(trusted, item) { app.isTrusted(item) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Cerberus.colors.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).navigationBarsPadding().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(item.packageName, 56.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Heading(item.label)
                    Text(item.packageName, style = Cerberus.type.mono, color = Cerberus.colors.muted)
                }
            }
            RiskDetails(item, threat, isTrusted)
            Text("${item.source}. Versão ${item.version}, atualizado ${Format.moment(item.updatedAt)}.", style = Cerberus.type.small, color = Cerberus.colors.muted)
            if (!item.system) {
                val risky = threat != null || item.report.level == RiskLevel.HIGH
                CerberusButton("Desinstalar", { uninstall(context, item.packageName); onClose() }, Modifier.fillMaxWidth(), if (risky && !isTrusted) ButtonKind.DANGER else ButtonKind.SECONDARY, Glyph.TRASH)
                if (risky || isTrusted) CerberusButton(if (isTrusted) "Deixar de confiar" else "Confiar neste app", { app.setTrusted(item, !isTrusted) }, Modifier.fillMaxWidth(), ButtonKind.QUIET)
            }
            CerberusButton("Permissões no Android", {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", item.packageName, null)))
            }, Modifier.fillMaxWidth(), ButtonKind.QUIET)
        }
    }
}

@Composable
fun RiskDetails(item: InspectedApp, threat: Threat?, trusted: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusText(summary(item, threat, trusted), if (trusted) Tone.NEUTRAL else threat?.tone() ?: item.report.level.tone())
        threat?.detections?.first()?.detail?.let { Text(it, style = Cerberus.type.body) }
        item.report.reasons.forEach { reason ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Glyph(Glyph.CHEVRON, Modifier.padding(top = 3.dp), size = 16.dp, tint = Cerberus.colors.accentText)
                Text(reason, style = Cerberus.type.body)
            }
        }
        if (item.report.reasons.isNotEmpty() && threat == null) {
            Text("São indícios, não uma sentença: apps legítimos também usam essas permissões.", style = Cerberus.type.small, color = Cerberus.colors.muted)
        }
    }
}

/** Remover um app sempre passa pela confirmação do próprio Android. */
private fun uninstall(context: Context, packageName: String) =
    context.startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null)))
