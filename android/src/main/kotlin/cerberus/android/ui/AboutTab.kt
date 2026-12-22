package cerberus.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cerberus.android.CerberusApp
import cerberus.ui.about.AboutInfo
import cerberus.ui.about.AboutSections
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.IconAction
import cerberus.ui.theme.Cerberus

private val info = AboutInfo(
    summary = "O Cerberus compara apps e arquivos com amostras conhecidas, apps espiões e as regras do motor YARA-X, avalia o risco pelo que cada app pode fazer e corta a internet dos apps que você escolher.",
    limits = "Ele é uma segunda opinião: mantenha o Play Protect ligado. A internet só é usada para buscar no GitHub versões novas do Cerberus e da base de detecção; nada do que ele vê sai do aparelho.",
    stack = "Kotlin, Jetpack Compose e YARA-X",
    licenses = listOf(
        "Kotlin, Jetpack Compose, AndroidX" to "Apache 2.0",
        "YARA-X" to "BSD de 3 cláusulas, VirusTotal",
        "Regras YARA Forge" to "Reúne coleções públicas; cada regra mantém a própria licença",
        "Hashes da ESET" to "BSD de 2 cláusulas, ESET",
        "Hashes do signature-base" to "Detection Rule License 1.1, Florian Roth (github.com/Neo23x0/signature-base)",
        "Apps espiões: stalkerware-indicators" to "CC BY 4.0, Echap (github.com/AssoEchap/stalkerware-indicators)",
        "JNA" to "Apache 2.0",
        "Bouncy Castle" to "MIT",
        "Marcellus, Instrument Sans, JetBrains Mono" to "SIL Open Font License 1.1",
    ),
)

@Composable
fun AboutTab(app: CerberusApp, onClose: () -> Unit) {
    val auto by app.checkUpdates.collectAsStateWithLifecycle()
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Cerberus.colors.background).navigationBarsPadding()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Glyph.BACK, "Voltar", onClose, tint = Cerberus.colors.text)
            Heading("Sobre")
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AboutSections(info, app.updater, auto, app::setCheckUpdates)
        }
    }
}
