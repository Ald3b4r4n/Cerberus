package cerberus.core

import cerberus.core.scan.Detection
import cerberus.core.scan.Layer
import cerberus.core.scan.Threat
import cerberus.core.scan.Verdict
import cerberus.core.startup.Signature
import cerberus.core.startup.StartupInspector
import cerberus.core.startup.StartupItem
import cerberus.core.startup.StartupSource
import cerberus.core.startup.Trust
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StartupTest {
    private val inspector = StartupInspector("C:\\Windows", listOf("C:\\Users\\Eu\\AppData\\Local\\Temp", "C:\\Users\\Eu\\Downloads", "C:\\Users\\Public"))
    private val unsigned = Signature(Trust.UNSIGNED)
    private val microsoft = Signature(Trust.VALID, "Microsoft Windows", system = true)
    private val powershell = "C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe"

    private fun review(program: String, args: String = "", signature: Signature = unsigned, source: StartupSource = StartupSource.RUN, enabled: Boolean = true) =
        inspector.review(StartupItem(source, "item", program, args, enabled = enabled), signature)

    @Test fun `programa comum sem assinatura nao gera aviso`() {
        val r = review("D:\\Programas\\Editor\\editor.exe")
        assertFalse(r.needsAttention)
        assertEquals(1, r.reasons.size)
    }

    @Test fun `sem assinatura e em pasta temporaria chama atencao`() {
        assertTrue(review("C:\\Users\\Eu\\AppData\\Local\\Temp\\x\\a.exe").needsAttention)
        assertTrue(review("c:/users/eu/downloads/a.exe").needsAttention)
        assertTrue(review("C:\\Users\\Eu\\Downloads\\a.bat", signature = Signature(Trust.UNKNOWN)).needsAttention)
        assertFalse(review("C:\\Users\\Eu\\Downloads\\a.exe", signature = Signature(Trust.VALID, "Empresa")).needsAttention)
        assertFalse(review("C:\\Users\\Eu\\DownloadsAntigos\\a.exe").needsAttention)
    }

    @Test fun `assinatura adulterada, nome do sistema e documento falso sao sinais fortes`() {
        assertTrue(review("D:\\App\\app.exe", signature = Signature(Trust.TAMPERED, "Empresa")).needsAttention)
        assertTrue(review("D:\\App\\svchost.exe").needsAttention)
        assertFalse(review("C:\\Windows\\System32\\svchost.exe", "-k netsvcs", microsoft, StartupSource.SERVICE).needsAttention)
        assertTrue(review("D:\\Docs\\nota fiscal.pdf.exe").needsAttention)
        assertTrue(review("D:\\Docs\\nota.pdf      .scr").needsAttention)
    }

    @Test fun `script vindo da internet ou codificado chama atencao mesmo com o powershell assinado`() {
        assertTrue(review(powershell, "-e " + "AAAA".repeat(12), microsoft, StartupSource.TASK).needsAttention)
        assertTrue(review(powershell, "http://exemplo.invalid/a", microsoft).needsAttention)
        assertTrue(review("C:\\Windows\\System32\\mshta.exe", "a.hta", microsoft).needsAttention)
        assertTrue(review(powershell, "-WindowStyle Hidden -File C:\\Users\\Eu\\Downloads\\a.ps1", microsoft).needsAttention)
    }

    @Test fun `uso legitimo do powershell e do rundll32 nao gera aviso`() {
        assertFalse(review(powershell, "-NoProfile -WindowStyle Hidden -File D:\\Ferramentas\\copia.ps1", microsoft).needsAttention)
        assertFalse(review(powershell, "-NoProfile -ExecutionPolicy Bypass -File D:\\Ferramentas\\copia-de-seguranca-dos-documentos-da-familia.ps1", microsoft).needsAttention)
        assertFalse(review("C:\\Windows\\System32\\rundll32.exe", "/d acproxy.dll,PerformAutochkOperations", microsoft, StartupSource.TASK).needsAttention)
    }

    @Test fun `substituicao de programa sempre avisa e item desligado nunca`() {
        assertTrue(review("D:\\x\\y.exe", source = StartupSource.REPLACEMENT, signature = microsoft).needsAttention)
        assertFalse(review("C:\\Users\\Eu\\Downloads\\a.exe", enabled = false).needsAttention)
    }

    @Test fun `pecas da microsoft sem nada estranho sao rotina`() {
        assertTrue(review("C:\\Windows\\System32\\svchost.exe", "-k x", microsoft, StartupSource.SERVICE).routine)
        assertFalse(review("C:\\Windows\\System32\\x.exe", signature = microsoft).routine)
        // O nome no certificado só vale se a assinatura conferir.
        assertFalse(Signature(Trust.TAMPERED, "Microsoft Corporation").byMicrosoft)
        assertFalse(Signature(Trust.VALID, "Microsofty Ltda").byMicrosoft)
    }

    @Test fun `item aceito volta a avisar se o comando mudar`() {
        val a = StartupItem(StartupSource.RUN, "App", "C:\\A.exe", "/s")
        assertEquals(a.key, a.copy(program = "c:\\a.exe", enabled = false).key)
        assertNotEquals(a.key, a.copy(arguments = "/x").key)
    }

    @Test fun `programa indesejado e separado de malware`() {
        fun threat(vararg names: Pair<String, Verdict>) = Threat("a", "a", "0", 1, names.map { Detection(Layer.YARA, it.first, it.second) })
        assertTrue(threat("PUA_Barra_De_Busca" to Verdict.SUSPICIOUS).unwanted)
        assertTrue(threat("SIGNATURE_BASE_HKTL_Exemplo" to Verdict.SUSPICIOUS).unwanted)
        assertFalse(threat("SUSP_Exemplo" to Verdict.SUSPICIOUS).unwanted)
        assertFalse(threat("PUA_Exemplo" to Verdict.SUSPICIOUS, "SUSP_Outra" to Verdict.SUSPICIOUS).unwanted)
        assertFalse(threat("MAL_Exemplo" to Verdict.MALICIOUS, "PUA_Exemplo" to Verdict.SUSPICIOUS).unwanted)
    }
}
