package cerberus.core.startup

enum class StartupSource(val label: String) {
    RUN("Registro do Windows"),
    FOLDER("Pasta Inicializar"),
    TASK("Tarefa agendada"),
    SERVICE("Serviço"),
    REPLACEMENT("No lugar de outro programa"),
}

/** Um ponto em que algo abre sozinho com o Windows. */
data class StartupItem(
    val source: StartupSource,
    val name: String,
    /** Programa que o Windows executa, já com o caminho completo; `null` quando não foi possível descobrir. */
    val program: String?,
    val arguments: String = "",
    /** O programa ainda está no disco. */
    val exists: Boolean = true,
    val enabled: Boolean = true,
    /** Dá para ligar e desligar sem ser administrador. */
    val switchable: Boolean = false,
) {
    /** Muda se o comando mudar: um item já aceito volta a chamar atenção quando passa a abrir outra coisa. */
    val key: String get() = "$source|$name|${program?.lowercase()}|$arguments"
}

enum class Trust { VALID, UNSIGNED, TAMPERED, UNKNOWN }

/** Resultado da conferência da assinatura digital de um arquivo. */
data class Signature(
    val trust: Trust,
    val signer: String? = null,
    /** Peça do próprio Windows. */
    val system: Boolean = false,
) {
    val byMicrosoft: Boolean get() = trust == Trust.VALID && (system || signer.orEmpty().startsWith("Microsoft "))
}

data class StartupReview(val item: StartupItem, val signature: Signature, val reasons: List<String>, val needsAttention: Boolean) {
    /** Peças da Microsoft sem nada estranho: existem às dezenas e só atrapalhariam a lista. */
    val routine: Boolean get() = signature.byMicrosoft && !needsAttention && item.source != StartupSource.RUN && item.source != StartupSource.FOLDER
}

/**
 * Aponta o que é incomum em quem abre com o Windows. São indícios, não uma sentença: um sinal
 * fraco sozinho (como falta de assinatura) é comum em programas legítimos e não gera aviso.
 */
class StartupInspector(windowsDir: String, unusualFolders: List<String>) {
    private val windows = normalize(windowsDir)
    private val unusual = unusualFolders.map(::normalize)

    fun review(item: StartupItem, signature: Signature): StartupReview {
        val strong = mutableListOf<String>()
        val weak = mutableListOf<String>()
        val path = item.program?.let(::normalize).orEmpty()
        val file = path.substringAfterLast('\\')
        val host = file.removeSuffix(".exe")

        if (item.source == StartupSource.REPLACEMENT) strong += "Abre no lugar de um programa do Windows"
        if (signature.trust == Trust.TAMPERED) strong += "A assinatura digital não confere: o arquivo mudou depois de assinado"
        if (file in SYSTEM_NAMES && !path.startsWith("$windows\\")) strong += "Usa o nome de um programa do Windows, mas fica fora da pasta dele"
        if (DISGUISED.containsMatchIn(file)) strong += "O nome imita um documento, mas é um programa"

        if (host in SCRIPT_HOSTS) {
            val arguments = item.arguments.lowercase()
            when {
                REMOTE.containsMatchIn(arguments) -> strong += "Usa o $host para buscar ou montar um script escondido"
                host == "mshta" -> strong += "Usa o mshta, um recurso antigo do Windows muito aproveitado em golpes"
                HIDDEN.containsMatchIn(arguments) -> weak += "Executa um script com a janela escondida"
            }
            if (unusual.any { "$it\\" in arguments.replace('/', '\\') }) weak += "O script fica em uma pasta de arquivos temporários ou baixados"
        }
        if (unusual.any { path.startsWith("$it\\") }) weak += "Fica em uma pasta de arquivos temporários ou baixados"
        if (file.substringAfterLast('.', "") in SCRIPTS) weak += "É um script, não um programa"
        else if (item.exists && signature.trust == Trust.UNSIGNED) weak += "Não tem assinatura digital, então não dá para confirmar quem fez"

        return StartupReview(item, signature, strong + weak, item.enabled && (strong.isNotEmpty() || weak.size >= 2))
    }

    private fun normalize(path: String) = path.replace('/', '\\').trimEnd('\\').lowercase()

    private companion object {
        val SYSTEM_NAMES = setOf(
            "svchost.exe", "lsass.exe", "csrss.exe", "winlogon.exe", "services.exe", "smss.exe", "wininit.exe",
            "explorer.exe", "taskhostw.exe", "dwm.exe", "spoolsv.exe", "conhost.exe", "rundll32.exe",
        )
        val SCRIPT_HOSTS = setOf("powershell", "pwsh", "cmd", "wscript", "cscript", "mshta", "rundll32", "regsvr32", "certutil", "bitsadmin")
        val SCRIPTS = setOf("bat", "cmd", "vbs", "vbe", "js", "jse", "wsf", "ps1", "hta")
        val DISGUISED = Regex("\\.(pdf|docx?|xlsx?|jpe?g|png|txt|mp4)\\s*\\.(exe|scr|com|pif|bat|cmd|vbs|js|ps1)$")

        /** Endereço da internet ou um bloco codificado longo no lugar de um script legível. */
        val REMOTE = Regex("https?://|javascript:|vbscript:|frombase64|(^|\\s)-e[a-z]*\\s+[a-z0-9+/=]{40,}")
        val HIDDEN = Regex("-w[a-z]*\\s+hid")
    }
}
