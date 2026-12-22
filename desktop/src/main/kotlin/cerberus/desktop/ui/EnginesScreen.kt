package cerberus.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cerberus.desktop.Controller
import cerberus.desktop.Work
import cerberus.desktop.engine.ClamAvService
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.MeanderProgress
import cerberus.ui.components.Panel
import cerberus.ui.components.StatusText
import cerberus.ui.components.Tone
import cerberus.ui.theme.Cerberus

@Composable
fun EnginesScreen(controller: Controller) {
    val rules by controller.rules.collectAsState()
    val rulesWork by controller.rulesWork.collectAsState()
    val clam by controller.clamState.collectAsState()
    val clamWork by controller.clamWork.collectAsState()
    val test by controller.selfTest.collectAsState()
    var removing by remember { mutableStateOf(false) }

    Page("Motores", "Cada arquivo passa pelas camadas em sequência, da mais rápida para a mais completa.") {
        Engine(
            "Base de detecção", if (rules.count > 0) Tone.SAFE else Tone.WARNING,
            rules.info.installedAt?.let { "Em uso desde ${Format.moment(it)}" } ?: "Não carregada",
            "Reúne tudo que as camadas abaixo consultam. Uma base nova só entra em uso depois de aberta por inteiro e testada contra arquivos do Windows.",
            rulesWork,
        ) {
            CerberusButton("Procurar atualização", { controller.updateRules() }, glyph = Glyph.REFRESH)
            if (rules.info.canRollBack) CerberusButton("Voltar à anterior", controller::rollBackRules, kind = ButtonKind.QUIET)
        }
        Engine(
            "Lista de hashes", if (rules.info.hashes > 0) Tone.SAFE else Tone.WARNING,
            if (rules.info.hashes > 0) Format.plural(rules.info.hashes, "arquivo conhecido", "arquivos conhecidos") else "Vazia",
            "Reconhece na hora arquivos idênticos a amostras publicadas por pesquisadores. Basta um byte diferente para escapar daqui; por isso existem as camadas seguintes.",
        )
        Engine(
            "YARA-X", if (rules.count > 0) Tone.SAFE else Tone.WARNING,
            if (rules.count > 0) "${Format.count(rules.count)} regras" else if (rules.available) "Sem regras" else "Motor não encontrado",
            "Reconhece famílias de malware por padrões, mesmo em arquivos que ninguém viu antes. As regras vêm do YARA Forge.",
        )
        Engine(
            "ClamAV", if (clam == ClamAvService.State.RUNNING) Tone.SAFE else Tone.NEUTRAL,
            when (clam) {
                ClamAvService.State.NOT_INSTALLED -> "Não instalado (opcional)"
                ClamAvService.State.STOPPED -> "Desligado"
                ClamAvService.State.STARTING -> "Iniciando"
                ClamAvService.State.RUNNING -> "Ligado"
            },
            "Milhões de assinaturas mantidas pela Cisco Talos. Amplia a cobertura, mas baixa centenas de MB e usa mais de 1 GB de memória enquanto está ligado.",
            clamWork,
        ) {
            when (clam) {
                ClamAvService.State.NOT_INSTALLED -> CerberusButton("Baixar e ligar", controller::installClamAv, glyph = Glyph.DOWNLOAD)
                ClamAvService.State.RUNNING -> {
                    CerberusButton("Atualizar base", controller::updateClamAv, glyph = Glyph.REFRESH)
                    CerberusButton("Desligar", controller::stopClamAv, kind = ButtonKind.QUIET)
                }
                else -> {
                    CerberusButton("Ligar", controller::startClamAv)
                    CerberusButton("Remover", { removing = true }, kind = ButtonKind.QUIET)
                }
            }
        }
        Panel {
            Heading("Autoteste")
            Text(
                "Passa por cada motor o arquivo EICAR, inofensivo e feito para isso. Ele existe só na memória: nada perigoso toca o disco.",
                Modifier.padding(top = 8.dp, bottom = 14.dp), style = Cerberus.type.body, color = Cerberus.colors.muted,
            )
            test?.let { results ->
                Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    results.forEach { StatusText("${it.layer.label}: ${if (it.passed) "detectou (${it.message})" else it.message}", if (it.passed) Tone.SAFE else Tone.DANGER) }
                }
            }
            CerberusButton("Testar motores", controller::runSelfTest, glyph = Glyph.CHECK)
        }
    }
    if (removing) Confirm("Remover o ClamAV?", "O programa e a base dele são apagados do disco. Dá para baixar de novo depois.", "Remover", controller::removeClamAv, { removing = false })
}

@Composable
private fun Engine(name: String, tone: Tone, state: String, text: String, work: Work? = null, actions: (@Composable () -> Unit)? = null) {
    Panel {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading(name)
            StatusText(state, tone)
        }
        Text(text, Modifier.padding(top = 8.dp, bottom = if (actions == null) 0.dp else 14.dp), style = Cerberus.type.body, color = Cerberus.colors.muted)
        if (work != null) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(work.fraction?.let { "${work.stage}: ${(it * 100).toInt()}%" } ?: work.stage, style = Cerberus.type.small)
            MeanderProgress(work.fraction)
        } else if (actions != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}
