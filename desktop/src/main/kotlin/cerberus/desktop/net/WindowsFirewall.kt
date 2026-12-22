package cerberus.desktop.net

import cerberus.desktop.system.PowerShell
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.ShellAPI
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Bloqueio por programa com regras do Firewall do Windows (que usa a Windows Filtering Platform).
 *
 * As regras valem mesmo com o Cerberus fechado e aparecem no painel do Windows, então o usuário
 * nunca fica preso a elas. Ler não exige administrador; mudar pede a confirmação do Windows.
 */
object WindowsFirewall {
    private const val POLICY = "SYSTEM\\CurrentControlSet\\Services\\SharedAccess\\Parameters\\FirewallPolicy"
    private const val PREFIX = "Cerberus-"

    data class Status(val enabled: Boolean, val blocked: Set<String>)

    fun status(): Status {
        val enabled = listOf("StandardProfile", "PublicProfile").all { profile ->
            runCatching { Advapi32Util.registryGetIntValue(WinReg.HKEY_LOCAL_MACHINE, "$POLICY\\$profile", "EnableFirewall") == 1 }.getOrDefault(false)
        }
        val rules = runCatching { Advapi32Util.registryGetValues(WinReg.HKEY_LOCAL_MACHINE, "$POLICY\\FirewallRules") }.getOrDefault(emptyMap())
        return Status(enabled, rules.entries.filter { it.key.startsWith(PREFIX) }.mapNotNull { blockedProgram(it.value.toString()) }.toSet())
    }

    /** Extrai o programa de uma regra ativa de bloqueio de saída no formato do registro. */
    internal fun blockedProgram(rule: String): String? {
        val fields = rule.split('|').mapNotNull { f -> f.indexOf('=').takeIf { it > 0 }?.let { f.substring(0, it) to f.substring(it + 1) } }.toMap()
        if (fields["Action"] != "Block" || fields["Active"] != "TRUE" || fields["Dir"] != "Out") return null
        return fields["App"]?.lowercase()
    }

    fun setBlocked(program: File, blocked: Boolean) {
        val path = program.absolutePath
        if (blocked) require(program.isFile) { "O programa não existe mais" }
        elevate(if (blocked) blockScript(path) else unblockScript(path))
        val now = path.lowercase() in status().blocked
        if (now != blocked) throw IOException("O Windows não aplicou a mudança. Uma política da empresa pode estar no controle do firewall.")
    }

    private fun ruleId(path: String) =
        PREFIX + MessageDigest.getInstance("SHA-256").digest(path.lowercase().toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    internal fun blockScript(path: String): String {
        val id = ruleId(path)
        val label = "Cerberus: bloquear " + File(path).name
        return unblockScript(path) + ";" + listOf("Outbound" to "saida", "Inbound" to "entrada").joinToString(";") { (dir, suffix) ->
            "New-NetFirewallRule -Name ${PowerShell.quote("$id-$suffix")} -DisplayName ${PowerShell.quote("$label ($suffix)")} -Group 'Cerberus' " +
                "-Direction $dir -Action Block -Program ${PowerShell.quote(path)} -Profile Any -ErrorAction Stop | Out-Null"
        }
    }

    internal fun unblockScript(path: String): String {
        val id = ruleId(path)
        return "Remove-NetFirewallRule -Name ${PowerShell.quote("$id-saida")},${PowerShell.quote("$id-entrada")} -ErrorAction SilentlyContinue"
    }

    private fun elevate(script: String) {
        val info = ShellAPI.SHELLEXECUTEINFO().apply {
            fMask = Shell32.SEE_MASK_NOCLOSEPROCESS
            lpVerb = "runas"
            lpFile = PowerShell.executable
            lpParameters = "-NoProfile -NonInteractive -WindowStyle Hidden -Command \"$script\""
            nShow = WinUser.SW_HIDE
        }
        if (!Shell32.INSTANCE.ShellExecuteEx(info)) {
            throw IOException(if (Kernel32.INSTANCE.GetLastError() == ERROR_CANCELLED) "Você cancelou a permissão do Windows" else "O Windows não autorizou a mudança")
        }
        try {
            if (Kernel32.INSTANCE.WaitForSingleObject(info.hProcess, 60_000) != WinBase.WAIT_OBJECT_0) throw IOException("O Windows demorou demais para aplicar a regra")
            val code = IntByReference()
            Kernel32.INSTANCE.GetExitCodeProcess(info.hProcess, code)
            if (code.value != 0) throw IOException("O Windows recusou a regra")
        } finally {
            Kernel32.INSTANCE.CloseHandle(info.hProcess)
        }
    }

    private const val ERROR_CANCELLED = 1223
}
