package cerberus.android.ui

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cerberus.android.CerberusApp
import cerberus.ui.Format
import cerberus.ui.about.UpdateBanner
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Divider
import cerberus.ui.components.Glyph
import cerberus.ui.components.IconAction
import cerberus.ui.components.ListRow
import cerberus.ui.components.MeanderProgress
import cerberus.ui.components.Panel
import cerberus.ui.components.Toggle
import cerberus.ui.emblem.Guardian
import cerberus.ui.emblem.Mood
import cerberus.ui.emblem.Watch
import cerberus.ui.theme.Cerberus

/** Liga o firewall pedindo antes a autorização de VPN do Android. */
@Composable
fun rememberFirewallSwitch(app: CerberusApp): (Boolean) -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) app.setFirewall(true) }
    return remember(app) {
        { on ->
            val permission = if (on) VpnService.prepare(app) else null
            if (permission != null) ask.launch(permission) else app.setFirewall(on)
        }
    }
}

@Composable
private fun rememberGuardSwitch(app: CerberusApp): (Boolean) -> Unit {
    // Sem a permissão a vigilância funciona, mas o aviso só aparece dentro do app.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { app.setGuard(true) }
    return remember(app) {
        { on -> if (on && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else app.setGuard(on) }
    }
}

@Composable
fun GuardTab(app: CerberusApp, onTab: (Tab) -> Unit, onAbout: () -> Unit) {
    val apps by app.apps.collectAsStateWithLifecycle()
    val trusted by app.trusted.collectAsStateWithLifecycle()
    val guard by app.guardRunning.collectAsStateWithLifecycle()
    val firewall by app.firewallRunning.collectAsStateWithLifecycle()
    val blocked by app.blocked.collectAsStateWithLifecycle()
    val base by app.baseState.collectAsStateWithLifecycle()
    val alerts = remember(apps, trusted) { app.needsAttention(apps) }
    val setGuard = rememberGuardSwitch(app)
    val setFirewall = rememberFirewallSwitch(app)

    val watch = Watch(left = apps.analyzedAt != null, center = guard, right = firewall)
    val mood = if (alerts.isNotEmpty()) Mood.ALARM else if (apps.progress != null || apps.analyzedAt == null) Mood.SCANNING else Mood.CALM

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconAction(Glyph.INFO, "Sobre o Cerberus", onAbout, Modifier.align(Alignment.End).offset(x = 10.dp).padding(top = 6.dp))
        UpdateBanner(app.updater, Modifier.padding(top = 6.dp, bottom = 26.dp))
        Guardian(watch, mood, "Cérbero com ${watch.awake} de 3 cabeças acordadas", Modifier.padding(bottom = 22.dp).fillMaxWidth(0.62f).widthIn(max = 300.dp))
        val (title, text) = when {
            alerts.isNotEmpty() -> Format.plural(alerts.size, "app pede cuidado", "apps pedem cuidado") to "Veja os motivos e decida se quer manter."
            apps.progress != null || apps.analyzedAt == null -> "Farejando apps" to null
            watch.awake == 3 -> "As três cabeças estão acordadas" to "Nenhum app de alto risco neste aparelho."
            watch.awake == 2 -> "Uma cabeça está dormindo" to "Nenhum app de alto risco. Ligue abaixo o que falta."
            else -> "Duas cabeças estão dormindo" to "Nenhum app de alto risco. Ligue abaixo o que falta."
        }
        Text(title, Modifier.semantics { heading() }, style = Cerberus.type.title, textAlign = TextAlign.Center)
        text?.let { Text(it, Modifier.padding(top = 8.dp), style = Cerberus.type.body, color = Cerberus.colors.muted, textAlign = TextAlign.Center) }

        Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val progress = apps.progress
            when {
                progress != null -> {
                    MeanderProgress(if (progress.second == 0) null else progress.first.toFloat() / progress.second)
                    Text(if (progress.second == 0) "Preparando" else "${progress.first} de ${progress.second} apps", style = Cerberus.type.small, color = Cerberus.colors.muted)
                }
                alerts.isNotEmpty() -> CerberusButton("Ver apps", { onTab(Tab.APPS) }, Modifier.fillMaxWidth(), ButtonKind.DANGER, Glyph.ALERT)
                else -> CerberusButton("Analisar tudo", { app.analyzeApps(deep = true) }, Modifier.fillMaxWidth(), ButtonKind.PRIMARY, Glyph.SCAN)
            }
        }

        Panel(padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
            ListRow(
                "Apps", subtitle = apps.apps.count { !it.system }.let { mine ->
                    if (apps.analyzedAt == null) "Ainda não analisados" else if (mine == 0) "Nenhum instalado por você" else Format.plural(mine, "app instalado por você", "apps instalados por você")
                },
                leading = { Head(Glyph.APPS, watch.left) }, onClick = { onTab(Tab.APPS) },
            ) { Glyph(Glyph.CHEVRON, tint = Cerberus.colors.muted) }
            Divider()
            ListRow("Novas instalações", onClick = { setGuard(!guard) }, subtitle = if (guard) "Cada app novo é analisado na hora" else "Desligado: apps novos entram sem análise", leading = { Head(Glyph.DOWNLOAD, watch.center) }) {
                Toggle(guard, setGuard, "Vigiar novas instalações")
            }
            Divider()
            ListRow(
                "Rede",
                subtitle = when {
                    firewall -> Format.plural(blocked.size, "app sem internet", "apps sem internet")
                    blocked.isEmpty() -> "Escolha apps para cortar a internet"
                    else -> "Desligado: ${Format.plural(blocked.size, "app escolhido", "apps escolhidos")}"
                },
                leading = { Head(Glyph.GATE, watch.right) }, onClick = { onTab(Tab.NETWORK) },
            ) { if (blocked.isEmpty()) Glyph(Glyph.CHEVRON, tint = Cerberus.colors.muted) else Toggle(firewall, setFirewall, "Firewall") }
            Divider()
            ListRow(
                "Base de detecção",
                subtitle = base.stage ?: base.error ?: listOfNotNull(
                    "${Format.count(base.info.hashes)} arquivos conhecidos",
                    if (base.yara) "${Format.count(base.info.rules)} regras" else "sem o motor YARA-X neste aparelho",
                    "${Format.count(base.info.apps)} sinais de apps espiões",
                ).joinToString(", "),
                leading = { Head(Glyph.SCAN, base.info.hashes > 0) },
            ) { if (base.stage == null) IconAction(Glyph.REFRESH, "Procurar uma base nova", { app.updateBase() }) }
        }

        Text(
            "Compara apps e arquivos com ameaças conhecidas e avalia o risco pelo que cada app pode fazer. Nada do que ele vê sai do aparelho.",
            Modifier.padding(vertical = 20.dp), style = Cerberus.type.small, color = Cerberus.colors.muted, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Head(glyph: Glyph, awake: Boolean) = Glyph(glyph, size = 24.dp, tint = if (awake) Cerberus.colors.accentText else Cerberus.colors.muted)
