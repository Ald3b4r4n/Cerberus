package cerberus.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import cerberus.core.quarantine.QuarantineItem
import cerberus.core.scan.Detection
import cerberus.core.scan.Layer
import cerberus.core.scan.Threat
import cerberus.core.scan.Verdict
import cerberus.core.startup.Signature
import cerberus.core.startup.StartupInspector
import cerberus.core.startup.StartupItem
import cerberus.core.startup.StartupSource
import cerberus.core.startup.Trust
import cerberus.desktop.net.ProgramTraffic
import cerberus.desktop.ui.AppShell
import cerberus.desktop.ui.NetworkContent
import cerberus.desktop.ui.Screen
import cerberus.ui.theme.Cerberus
import cerberus.ui.theme.CerberusTheme
import java.io.File
import kotlin.test.Test
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue

/**
 * Desenha as telas em PNG, sem abrir janela. Só roda quando pedido:
 * gradlew :desktop:test --tests "*Screenshots" -Pcapturas=pasta
 */
class Screenshots {
    private val out = System.getProperty("cerberus.capturas")?.let(::File)

    @Test fun capture() {
        assumeTrue(out != null)
        out!!.mkdirs()
        val data = File(out.parentFile, "dados-captura").apply { mkdirs() }
        val folders = listOf("Downloads", "Área de Trabalho").map { File(out.parentFile, "exemplo/$it").apply { mkdirs() } }
        repeat(400) { File(folders[0], "documento-$it.txt").writeText("conteúdo $it") }
        System.setProperty("cerberus.dados", data.path)
        SettingsFile(File(data, "ajustes.json")).save(Settings(watchFolders = folders.map { it.path }))
        Controller(AppDirs.resolve()).use { controller ->
            val limit = System.currentTimeMillis() + 60_000
            while (controller.rules.value.count == 0 && System.currentTimeMillis() < limit) Thread.sleep(200)
            controller.runSelfTest()
            shot(controller, Screen.GUARD, "guarda", true)
            controller.startScan(folders)
            while (controller.scan.value.finishedAt == null) Thread.sleep(50)
            Thread.sleep(200)
            shot(controller, Screen.GUARD, "guarda-apos-analise", true)
            shot(controller, Screen.GUARD, "guarda-clara", false)
            shot(controller, Screen.SCAN, "analisar", true)
            shot(controller, Screen.QUARANTINE, "quarentena-vazia", true)
            shot(controller, Screen.ENGINES, "motores", true)
            shot(controller, Screen.SETTINGS, "ajustes", true, height = 1500)
            shot(controller, Screen.SETTINGS, "ajustes-claro", false)
            shot(controller, Screen.NETWORK, "rede", true)
            shot(controller, Screen.ABOUT, "sobre", true, height = 2000)
            shot(controller, Screen.ABOUT, "sobre-claro", false)
            controller.showExample(examples, quarantined, startup, mapOf(examples[1].container!!.lowercase() to Signature(Trust.VALID, "Remota Tecnologia Ltda")))
            shot(controller, Screen.GUARD, "guarda-alarme", true)
            shot(controller, Screen.SCAN, "ameacas", true)
            shot(controller, Screen.SCAN, "ameacas-claro", false)
            shot(controller, Screen.QUARANTINE, "quarentena", true)
            shot(controller, Screen.STARTUP, "inicializacao", true)
            shot(controller, Screen.STARTUP, "inicializacao-claro", false)
            shot(controller, Screen.GUARD, "guarda-minima", true, 980, 640)
            draw("rede-exemplo", true) { NetworkContent(network, null) { _, _ -> } }
            draw("rede-exemplo-claro", false) { NetworkContent(network, null) { _, _ -> } }
        }
    }

    private fun shot(controller: Controller, screen: Screen, name: String, dark: Boolean, width: Int = 1180, height: Int = 800) =
        draw(name, dark, width, height) { AppShell(controller, screen) {} }

    private fun draw(name: String, dark: Boolean, width: Int = 1180, height: Int = 800, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width, height, Density(1f)) { CerberusTheme(dark) { Box(Modifier.fillMaxSize().background(Cerberus.colors.background)) { content() } } }
        try {
            // Alguns quadros reais: fontes, fluxos de dados e animações precisam assentar.
            var image = scene.render(0)
            for (i in 1..25) {
                Thread.sleep(30)
                image = scene.render(i * 60_000_000L)
            }
            File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally {
            scene.close()
        }
    }

    // Endereços reservados para documentação (RFC 5737).
    private val network = NetworkState(
        true, setOf("c:\\users\\voce\\downloads\\ferramenta-remota.exe"),
        listOf(
            ProgramTraffic(File("C:\\Users\\Voce\\AppData\\Local\\Temp\\atualiza.exe"), 1, listOf("203.0.113.9"), mapOf("203.0.113.9" to "Controla computadores infectados (exemplo)")),
            ProgramTraffic(File("C:\\Program Files\\Mozilla Firefox\\firefox.exe"), 6, listOf("198.51.100.7", "198.51.100.20", "192.0.2.4")),
        ),
        true,
    )
    private val examples = listOf(
        Threat("C:\\Users\\Voce\\Downloads\\fatura_dezembro.zip › fatura.exe", "C:\\Users\\Voce\\Downloads\\fatura_dezembro.zip", "a".repeat(64), 482_113,
            listOf(Detection(Layer.YARA, "MAL_Infostealer_Exemplo", Verdict.MALICIOUS, "Exemplo de detecção para a captura de tela"))),
        Threat("C:\\Users\\Voce\\Downloads\\ferramenta-remota.exe", "C:\\Users\\Voce\\Downloads\\ferramenta-remota.exe", "b".repeat(64), 1_204_331,
            listOf(Detection(Layer.YARA, "SUSP_Remote_Tool_Exemplo", Verdict.SUSPICIOUS, "Programa de acesso remoto usado também em golpes"))),
    )
    private val startup = StartupInspector("C:\\Windows", listOf("C:\\Users\\Voce\\Downloads")).let { inspector ->
        fun item(source: StartupSource, name: String, program: String, signer: String?, arguments: String = "", enabled: Boolean = true, mine: Boolean = false) =
            inspector.review(StartupItem(source, name, program, arguments, enabled = enabled, switchable = mine), if (signer == null) Signature(Trust.UNSIGNED) else Signature(Trust.VALID, signer))
        listOf(
            item(StartupSource.RUN, "Ferramenta Remota", "C:\\Users\\Voce\\Downloads\\ferramenta-remota.exe", null, "--oculto", mine = true),
            item(StartupSource.RUN, "OneDrive", "C:\\Program Files\\Microsoft OneDrive\\OneDrive.exe", "Microsoft Corporation", "/background", mine = true),
            item(StartupSource.RUN, "Steam", "D:\\Jogos\\Steam\\steam.exe", "Valve Corp.", "-silent", enabled = false, mine = true),
            item(StartupSource.RUN, "SecurityHealth", "C:\\Windows\\System32\\SecurityHealthSystray.exe", "Microsoft Windows"),
            item(StartupSource.TASK, "Atualizador do navegador", "C:\\Program Files\\Mozilla Firefox\\updater.exe", "Mozilla Corporation"),
            item(StartupSource.SERVICE, "Spooler", "C:\\Windows\\System32\\spoolsv.exe", "Microsoft Windows"),
        )
    }
    private val quarantined = listOf(
        QuarantineItem("1", "C:\\Users\\Voce\\Downloads\\gerador-de-chaves.exe", "c".repeat(64), 734_003, "MAL_Trojan_Exemplo", "YARA-X", System.currentTimeMillis() - 5_400_000, ""),
        QuarantineItem("2", "C:\\Users\\Voce\\Desktop\\nota fiscal.pdf.scr", "d".repeat(64), 98_244, "Win.Downloader.Exemplo", "ClamAV", System.currentTimeMillis() - 100_000_000, ""),
    )
}
