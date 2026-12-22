package cerberus.core

import cerberus.core.apps.*
import cerberus.core.behavior.BurstDetector
import kotlin.random.Random
import kotlin.test.*

class BehaviorTest {
    private val random = Random(7).nextBytes(8192)

    @Test fun `entropia separa texto de conteudo criptografado`() {
        assertTrue(BurstDetector.entropy(random) > 7.9)
        assertTrue(BurstDetector.entropy("relatório de vendas do mês ".repeat(200).toByteArray()) < 5)
        assertTrue(BurstDetector.looksEncrypted("planilha.csv", random))
        assertTrue(BurstDetector.looksEncrypted("foto.jpg", random.copyOf().also { it[0] = 1; it[1] = 2 }))
        assertFalse(BurstDetector.looksEncrypted("foto.jpg", random.copyOf().also { it[0] = -1; it[1] = 0xD8.toByte(); it[2] = -1 }))
        assertFalse(BurstDetector.looksEncrypted("nota.txt", ByteArray(100)))
    }

    @Test fun `alerta em rajada criptografada uma vez so`() {
        val d = BurstDetector(windowMillis = 10_000, minFiles = 20)
        val alerts = (0 until 60).mapNotNull { d.onModified("C:/doc/$it.docx.locked", true, 1000L + it * 50) }
        assertEquals(1, alerts.size)
        assertEquals(20, alerts.single().files)
    }

    @Test fun `extrair zip ou editar devagar nao alerta`() {
        val d = BurstDetector(windowMillis = 10_000, minFiles = 20)
        assertTrue((0 until 500).all { d.onModified("p/$it.txt", it % 10 == 0, 1000L + it * 10) == null })
        val slow = BurstDetector(windowMillis = 10_000, minFiles = 20)
        assertTrue((0 until 100).all { slow.onModified("p/$it.bin", true, 1000L + it * 2000) == null })
        val same = BurstDetector(windowMillis = 10_000, minFiles = 20)
        assertTrue((0 until 100).all { same.onModified("banco.db", true, 1000L + it) == null })
    }

    private fun app(vararg p: String, store: Boolean = false, block: AppProfile.() -> AppProfile = { this }) = AppProfile(
        "a.b", "App", p.map { "android.permission.$it" }.toSet(), store, false, false, false, 35, false, false, false, true,
    ).block()

    @Test fun `perfil de trojan bancario e alto e app comum e baixo`() {
        val trojan = app("SYSTEM_ALERT_WINDOW", "READ_SMS", "SEND_SMS", "INTERNET") { copy(hasAccessibilityService = true) }
        assertEquals(RiskLevel.HIGH, AppRisk.evaluate(trojan).level)
        assertEquals(1, AppRisk.evaluate(trojan).toDetections().size)
        assertEquals(RiskLevel.LOW, AppRisk.evaluate(app("INTERNET", "CAMERA")).level)
        assertEquals(0, AppRisk.evaluate(trojan.copy(system = true)).score)
    }

    @Test fun `gerenciador de senhas da loja nao vira ameaca`() {
        val manager = app("SYSTEM_ALERT_WINDOW", "INTERNET", store = true) { copy(hasAccessibilityService = true) }
        assertEquals(RiskLevel.LOW, AppRisk.evaluate(manager).level)
    }
}
