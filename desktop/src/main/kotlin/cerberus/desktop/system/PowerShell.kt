package cerberus.desktop.system

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** O PowerShell que vem com o Windows, para o que o Java não alcança (assinaturas, tarefas, firewall). */
object PowerShell {
    val executable: String = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32\\WindowsPowerShell\\v1.0\\powershell.exe").path

    /**
     * Texto literal do PowerShell. Ele aceita também as aspas curvas como delimitador, então todas
     * são duplicadas: um nome de arquivo nunca pode virar comando num processo de administrador.
     */
    fun quote(text: String): String {
        require(text.none { it == '"' || it.code < 0x20 }) { "Caminho inválido" }
        return "'" + text.replace(Regex("['\u2018\u2019\u201A\u201B]")) { it.value + it.value } + "'"
    }

    /** O comando vai em texto claro, sem codificar: quem inspecionar o processo vê o que ele faz. */
    fun command(script: String, hidden: Boolean = false): List<String> {
        require('"' !in script) { "O script não pode ter aspas duplas" }
        return listOf(executable, "-NoProfile", "-NonInteractive") + (if (hidden) listOf("-WindowStyle", "Hidden") else emptyList()) + listOf("-Command", script)
    }

    /**
     * Executa e devolve as linhas que o script guardar em `$saida`. As linhas de [input] chegam a
     * ele em `$entrada`: caminhos nunca entram no texto do comando.
     */
    fun run(script: String, input: List<String> = emptyList(), timeoutSeconds: Long = 60): List<String> {
        val whole = "\$ErrorActionPreference='SilentlyContinue';\$ProgressPreference='SilentlyContinue';" +
            "\$entrada=@((New-Object IO.StreamReader([Console]::OpenStandardInput(),[Text.Encoding]::UTF8)).ReadToEnd().Split([char]10)|Where-Object{\$_});" +
            "\$saida=New-Object Collections.Generic.List[string];" + script +
            ";\$b=[Text.Encoding]::UTF8.GetBytes((\$saida -join [char]10));\$o=[Console]::OpenStandardOutput();\$o.Write(\$b,0,\$b.Length);\$o.Flush();exit 0"
        val process = ProcessBuilder(command(whole)).redirectError(ProcessBuilder.Redirect.DISCARD)
            // Herdada de um PowerShell 7, esta variável faria o do Windows carregar módulos errados.
            .apply { environment().keys.removeIf { it.equals("PSModulePath", true) } }.start()
        val guard = thread(isDaemon = true, name = "cerberus-powershell") {
            try {
                if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) process.destroyForcibly()
            } catch (e: InterruptedException) {
                // terminou antes do limite
            }
        }
        try {
            process.outputStream.use { it.write(input.joinToString("\n").toByteArray()) }
            val out = process.inputStream.readBytes().decodeToString()
            if (process.waitFor() != 0) throw IOException("O Windows não respondeu à consulta")
            return out.lines().filter { it.isNotBlank() }
        } finally {
            guard.interrupt()
        }
    }
}
