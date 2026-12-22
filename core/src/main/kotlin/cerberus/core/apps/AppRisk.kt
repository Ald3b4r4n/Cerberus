package cerberus.core.apps

import cerberus.core.scan.Detection
import cerberus.core.scan.Layer
import cerberus.core.scan.Verdict

/** O que o Android informa sobre um app instalado e que interessa para a análise. */
data class AppProfile(
    val packageName: String,
    val label: String,
    val permissions: Set<String>,
    val fromStore: Boolean,
    val system: Boolean,
    val debugSigned: Boolean,
    val debuggable: Boolean,
    val targetSdk: Int,
    val hasAccessibilityService: Boolean,
    val hasNotificationListener: Boolean,
    val hasDeviceAdmin: Boolean,
    val hasLauncherIcon: Boolean,
)

enum class RiskLevel { LOW, ATTENTION, HIGH }

data class RiskReport(val score: Int, val level: RiskLevel, val reasons: List<String>) {
    fun toDetections(): List<Detection> = if (level != RiskLevel.HIGH) emptyList() else
        listOf(Detection(Layer.APP_RISK, "Comportamento de risco", Verdict.SUSPICIOUS, reasons.joinToString("; ")))
}

/**
 * Pontua combinações de permissões típicas de trojans bancários, espiões e fraudes por SMS.
 *
 * É um indício, nunca uma sentença: o resultado máximo é "suspeito". Apps do sistema não entram,
 * e vir de uma loja reduz a nota, porque o app já passou por alguma análise.
 */
object AppRisk {
    private const val P = "android.permission."

    fun evaluate(app: AppProfile): RiskReport {
        if (app.system) return RiskReport(0, RiskLevel.LOW, emptyList())
        val reasons = mutableListOf<String>()
        var score = 0
        fun add(points: Int, why: String) {
            score += points
            reasons += why
        }

        fun has(name: String) = P + name in app.permissions
        val sms = has("READ_SMS") || has("RECEIVE_SMS")
        val overlay = has("SYSTEM_ALERT_WINDOW")
        val internet = has("INTERNET")

        if (app.hasAccessibilityService && overlay) add(40, "Pode ler a tela e desenhar por cima de outros apps, combinação usada por trojans bancários")
        else if (app.hasAccessibilityService) add(15, "Pode ler e controlar a tela (acessibilidade)")
        if (sms && internet) add(if (has("SEND_SMS")) 30 else 22, "Lê SMS e acessa a internet, o que permite roubar códigos de verificação")
        if (app.hasNotificationListener && internet) add(12, "Lê todas as notificações")
        if (app.hasDeviceAdmin) add(15, "Pede para ser administrador do aparelho, o que dificulta remover")
        if (has("REQUEST_INSTALL_PACKAGES") && !app.fromStore) add(15, "Pode instalar outros apps")
        if (has("RECORD_AUDIO") && has("ACCESS_BACKGROUND_LOCATION") && internet) add(20, "Microfone e localização em segundo plano")
        if ((has("READ_CALL_LOG") || has("PROCESS_OUTGOING_CALLS")) && internet) add(12, "Lê o histórico de chamadas")
        if (!app.hasLauncherIcon && !app.fromStore) add(20, "Não aparece na lista de apps")
        if (app.debugSigned) add(15, "Assinado com chave de teste")
        if (app.debuggable) add(8, "Compilado em modo de depuração")
        if (app.targetSdk < 26) add(12, "Feito para um Android antigo, com menos proteções")
        if (!app.fromStore && reasons.isNotEmpty()) add(10, "Veio de fora de uma loja")
        if (app.fromStore) score = (score * 0.5).toInt()

        val level = when {
            score >= 60 -> RiskLevel.HIGH
            score >= 30 -> RiskLevel.ATTENTION
            else -> RiskLevel.LOW
        }
        return RiskReport(score.coerceAtMost(100), level, reasons)
    }
}
