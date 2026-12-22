package cerberus.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cerberus.desktop.Controller
import cerberus.ui.about.AboutInfo
import cerberus.ui.about.AboutSections

private val info = AboutInfo(
    summary = "O Cerberus compara arquivos com amostras conhecidas e com as regras do motor YARA-X, vigia as pastas que você escolher, isola o que for perigoso em uma quarentena cifrada e controla quais programas acessam a internet.",
    limits = "Ele é uma segunda opinião: analisa os arquivos depois de gravados e não impede que um programa abra. Mantenha o Microsoft Defender ligado.",
    stack = "Kotlin e Compose, YARA-X",
    licenses = listOf(
        "YARA-X" to "BSD de 3 cláusulas, VirusTotal",
        "Regras YARA Forge" to "Reúne coleções públicas; cada regra mantém a própria licença",
        "Hashes da ESET" to "BSD de 2 cláusulas, ESET",
        "Hashes do signature-base" to "Detection Rule License 1.1, Florian Roth (github.com/Neo23x0/signature-base)",
        "Apps espiões: stalkerware-indicators" to "CC BY 4.0, Echap (github.com/AssoEchap/stalkerware-indicators)",
        "Endereços: Feodo Tracker e IPsum" to "Domínio público, abuse.ch e Miroslav Stampar",
        "ClamAV (opcional, baixado à parte)" to "GPL-2.0, Cisco Talos",
        "Kotlin, Compose Multiplatform, JNA" to "Apache 2.0",
        "Bouncy Castle" to "MIT",
        "Marcellus, Instrument Sans, JetBrains Mono" to "SIL Open Font License 1.1",
    ),
)

@Composable
fun AboutScreen(controller: Controller) {
    val settings by controller.settings.collectAsState()
    Page(null) { AboutSections(info, controller.updater, settings.checkForUpdates) { on -> controller.change { it.copy(checkForUpdates = on) } } }
}
