package cerberus.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cerberus.core.scan.ScanProgress
import cerberus.desktop.Activity
import cerberus.desktop.ActivityKind
import cerberus.desktop.Controller
import cerberus.desktop.ScanKind
import cerberus.ui.Format
import cerberus.ui.about.UpdateBanner
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Divider
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.ListRow
import cerberus.ui.components.MeanderProgress
import cerberus.ui.components.Panel
import cerberus.ui.components.StatusText
import cerberus.ui.components.Toggle
import cerberus.ui.components.Tone
import cerberus.ui.emblem.Guardian
import cerberus.ui.emblem.Mood
import cerberus.ui.emblem.Watch
import cerberus.ui.theme.Cerberus

@Composable
fun GuardScreen(controller: Controller, onNavigate: (Screen) -> Unit) {
    val rules by controller.rules.collectAsState()
    val rulesWork by controller.rulesWork.collectAsState()
    val watched by controller.watched.collectAsState()
    val network by controller.network.collectAsState()
    val pending by controller.pending.collectAsState()
    val scan by controller.scan.collectAsState()
    val settings by controller.settings.collectAsState()

    val watch = Watch(left = rules.count > 0, center = watched.isNotEmpty(), right = network.firewallOn)
    val mood = if (pending.isNotEmpty()) Mood.ALARM else if (scan.running) Mood.SCANNING else Mood.CALM

    Page(null) {
        UpdateBanner(controller.updater)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                when {
                    pending.isNotEmpty() -> {
                        Hero(Format.plural(pending.size, "ameaça encontrada", "ameaças encontradas"), "Nada foi apagado. Os arquivos continuam no lugar até você decidir o que fazer com cada um.")
                        Row { CerberusButton("Ver e resolver", { onNavigate(Screen.SCAN) }, kind = ButtonKind.DANGER, glyph = Glyph.ALERT) }
                    }
                    scan.running -> {
                        Hero("Farejando arquivos", null)
                        ScanStatus(scan)
                        Row { CerberusButton("Parar análise", controller::cancelScan, glyph = Glyph.STOP) }
                    }
                    rules.count == 0 -> {
                        Hero(
                            if (rulesWork != null) "Preparando a guarda" else "A base de detecção não abriu",
                            if (rules.available) if (rulesWork != null) "Na primeira vez, as regras são compiladas para este computador. Leva alguns segundos." else "Baixe a base de novo para voltar a reconhecer ameaças. São cerca de 2 MB." else "O motor YARA-X não foi encontrado nesta instalação. Instale o Cerberus de novo.",
                        )
                        rulesWork?.let {
                            Text(it.stage, style = Cerberus.type.small, color = Cerberus.colors.muted)
                            MeanderProgress(it.fraction)
                        } ?: Row { CerberusButton("Baixar a base", { controller.updateRules() }, kind = ButtonKind.PRIMARY, glyph = Glyph.DOWNLOAD, enabled = rules.available) }
                    }
                    else -> {
                        val last = settings.lastScan
                        Hero(
                            when (watch.awake) {
                                3 -> "As três cabeças estão acordadas"
                                2 -> "Uma cabeça está dormindo"
                                else -> "Duas cabeças estão dormindo"
                            },
                            when {
                                last == null -> "Este computador ainda não foi analisado. A análise rápida costuma levar poucos minutos."
                                last.files == 0L -> "A última análise, ${Format.moment(last.at)}, não encontrou nenhum arquivo para verificar."
                                last.threats == 0 -> "Nenhuma ameaça na última análise, ${Format.moment(last.at)}, em ${Format.plural(last.files, "arquivo", "arquivos")}."
                                else -> "A última análise, ${Format.moment(last.at)}, encontrou ${Format.plural(last.threats, "ameaça", "ameaças")}."
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CerberusButton("Analisar agora", { controller.startScan(ScanKind.QUICK) }, kind = ButtonKind.PRIMARY, glyph = Glyph.SCAN)
                            CerberusButton("Outras análises", { onNavigate(Screen.SCAN) }, kind = ButtonKind.QUIET)
                        }
                    }
                }
            }
            Guardian(watch, mood, "Cérbero com ${watch.awake} de 3 cabeças acordadas", Modifier.width(330.dp))
        }

        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Head(
                "Arquivos", Glyph.FILE, watch.left,
                if (watch.left) "${Format.count(rules.count)} regras e ${Format.count(rules.info.hashes)} hashes" else "Sem base carregada",
                "Reconhece malware quando você pede uma análise.",
            ) { CerberusButton("Ver motores", { onNavigate(Screen.ENGINES) }, Modifier.offset(x = (-12).dp), kind = ButtonKind.QUIET) }
            Head(
                "Pastas", Glyph.FOLDER, watch.center,
                if (watch.center) if (watched.size == 1) "Vigiando ${watched.single().name}" else "Vigiando ${watched.size} pastas" else "Vigilância desligada",
                "Analisa cada arquivo novo logo depois que ele chega.",
            ) { Toggle(settings.watchEnabled, controller::setWatching, "Vigiar pastas") }
            Head(
                "Rede", Glyph.GATE, watch.right,
                when {
                    !network.loaded -> "Verificando"
                    !watch.right -> "Firewall do Windows desligado"
                    network.blocked.isEmpty() -> "Firewall ligado"
                    else -> Format.plural(network.blocked.size, "programa bloqueado", "programas bloqueados")
                },
                "Corta o acesso à internet dos programas que você escolher.",
            ) { CerberusButton("Ver conexões", { onNavigate(Screen.NETWORK) }, Modifier.offset(x = (-12).dp), kind = ButtonKind.QUIET) }
        }

        if (settings.activity.isNotEmpty()) {
            Heading("Atividade recente", Modifier.padding(top = 12.dp))
            Column {
                settings.activity.take(6).forEachIndexed { i, a ->
                    if (i > 0) Divider()
                    ActivityRow(a)
                }
            }
        }
    }
}

@Composable
private fun Hero(title: String, text: String?) {
    Text(title, Modifier.semantics { heading() }, style = Cerberus.type.hero)
    text?.let { Text(it, style = Cerberus.type.body, color = Cerberus.colors.muted) }
}

@Composable
private fun RowScope.Head(title: String, glyph: Glyph, awake: Boolean, state: String, text: String, action: @Composable () -> Unit) {
    Panel(Modifier.weight(1f).fillMaxHeight()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(glyph, tint = if (awake) Cerberus.colors.accentText else Cerberus.colors.muted)
            Heading(title)
        }
        StatusText(state, if (awake) Tone.SAFE else Tone.WARNING, Modifier.padding(top = 10.dp))
        Text(text, Modifier.padding(top = 8.dp, bottom = 12.dp), style = Cerberus.type.small, color = Cerberus.colors.muted)
        Spacer(Modifier.weight(1f))
        action()
    }
}

@Composable
fun ScanStatus(scan: ScanProgress) {
    val c = Cerberus.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MeanderProgress(scan.fraction)
        scan.stage?.let { Text(it, style = Cerberus.type.small, color = c.accentText) }
        Text(
            scan.total?.let { "${Format.count(scan.scanned)} de ${Format.plural(it, "arquivo", "arquivos")}" } ?: "${Format.plural(scan.scanned, "arquivo", "arquivos")}, contando o restante",
            style = Cerberus.type.bodyStrong,
        )
        Text(scan.current, style = Cerberus.type.mono, color = c.muted, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
    }
}

@Composable
private fun ActivityRow(a: Activity) {
    val (glyph, tint) = when (a.kind) {
        ActivityKind.SCAN -> Glyph.SCAN to Cerberus.colors.muted
        ActivityKind.THREAT, ActivityKind.ALERT -> Glyph.ALERT to Cerberus.colors.danger
        ActivityKind.QUARANTINE -> Glyph.AMPHORA to Cerberus.colors.accentText
        ActivityKind.RESTORE -> Glyph.RESTORE to Cerberus.colors.muted
        ActivityKind.UPDATE -> Glyph.REFRESH to Cerberus.colors.muted
        ActivityKind.FIREWALL -> Glyph.GATE to Cerberus.colors.accentText
        ActivityKind.STARTUP -> Glyph.POWER to Cerberus.colors.accentText
    }
    ListRow(a.text, subtitle = a.detail, leading = { Glyph(glyph, tint = tint) }) {
        Text(Format.moment(a.at), style = Cerberus.type.small, color = Cerberus.colors.muted)
    }
}
