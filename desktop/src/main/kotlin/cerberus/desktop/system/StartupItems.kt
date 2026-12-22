package cerberus.desktop.system

import cerberus.core.startup.StartupItem
import cerberus.core.startup.StartupSource
import cerberus.desktop.WindowsShell
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Lê tudo que abre sozinho com o Windows. Não exige administrador e não altera nada ao ler. */
object StartupItems {
    private val HKCU = WinReg.HKEY_CURRENT_USER
    private val HKLM = WinReg.HKEY_LOCAL_MACHINE
    private const val CURRENT = "SOFTWARE\\Microsoft\\Windows\\CurrentVersion"
    private const val CURRENT_32 = "SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion"
    private const val NT = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion"
    private const val SERVICES = "SYSTEM\\CurrentControlSet\\Services"
    /** Onde o Gerenciador de Tarefas anota o que está desligado; a entrada original não é apagada. */
    private const val APPROVED = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved"

    private val windows = System.getenv("SystemRoot") ?: "C:\\Windows"

    fun load(): List<StartupItem> {
        val folders = WindowsShell.startup.flatMapIndexed { i, dir -> dir.listFiles().orEmpty().filter { it.isFile && !it.name.equals("desktop.ini", true) }.map { it to (i == 0) } }
        val shortcuts = folders.map { it.first }.filter { it.extension.lowercase() == "lnk" }
        // Sem o PowerShell perdem-se tarefas e atalhos, mas o restante da lista continua valendo.
        val lines = try {
            PowerShell.run(SCRIPT, shortcuts.map { it.path }).map { it.split('\t') }.filter { it.size == 4 }
        } catch (e: IOException) {
            emptyList()
        }
        val targets = lines.filter { it[0] == "L" }.associate { it[1].lowercase() to (it[2] to it[3]) }

        val inFolders = folders.map { (file, mine) ->
            val target = targets[file.path.lowercase()]
            val program = if (file in shortcuts) target?.first?.takeIf { it.isNotBlank() } else file.path
            item(StartupSource.FOLDER, file.name, program, target?.second.orEmpty(), enabled = approved(if (mine) HKCU else HKLM, "StartupFolder", file.name), switchable = mine)
        }
        val tasks = lines.filter { it[0] == "T" }.map { (_, name, program, arguments) ->
            val resolved = split(program.trim('"') + if (arguments.isBlank()) "" else " $arguments")
            item(StartupSource.TASK, name.trimStart('\\').substringAfterLast('\\'), resolve(program)?.path ?: resolved.first, arguments)
        }
        return (run() + inFolders + replacements() + tasks + services()).distinctBy { it.key }
    }

    private fun item(source: StartupSource, name: String, program: String?, arguments: String, enabled: Boolean = true, switchable: Boolean = false) =
        StartupItem(source, name, program, arguments.trim(), exists = program != null && File(program).isFile, enabled = enabled, switchable = switchable)

    private fun run(): List<StartupItem> {
        data class Place(val root: WinReg.HKEY, val key: String, val approval: String?, val mine: Boolean)
        return listOf(
            Place(HKCU, "$CURRENT\\Run", "Run", true),
            Place(HKCU, "$CURRENT\\RunOnce", null, false),
            Place(HKLM, "$CURRENT\\Run", "Run", false),
            Place(HKLM, "$CURRENT\\RunOnce", null, false),
            Place(HKLM, "$CURRENT_32\\Run", "Run32", false),
            Place(HKLM, "$CURRENT_32\\RunOnce", null, false),
        ).flatMap { place ->
            values(place.root, place.key).filter { it.key.isNotEmpty() && it.value is String }.map { (name, command) ->
                val (program, arguments) = split(command as String)
                item(StartupSource.RUN, name, program, arguments, enabled = place.approval == null || approved(place.root, place.approval, name), switchable = place.mine)
            }
        }
    }

    /** Programas trocados por outro (depurador de imagem) e a tela inicial do Windows, se não for a padrão. */
    private fun replacements(): List<StartupItem> {
        val options = "$NT\\Image File Execution Options"
        val debuggers = runCatching { Advapi32Util.registryGetKeys(HKLM, options).toList() }.getOrDefault(emptyList()).mapNotNull { name ->
            val command = text(HKLM, "$options\\$name", "Debugger") ?: return@mapNotNull null
            split(command).let { (program, arguments) -> item(StartupSource.REPLACEMENT, name, program, arguments) }
        }
        val shell = text(HKLM, "$NT\\Winlogon", "Shell")?.takeUnless { it.trim().equals("explorer.exe", true) }
        return debuggers + listOfNotNull(shell?.let { split(it) }?.let { (program, arguments) -> item(StartupSource.REPLACEMENT, "explorer.exe", program, arguments) })
    }

    private fun services(): List<StartupItem> = runCatching { Advapi32Util.registryGetKeys(HKLM, SERVICES).toList() }.getOrDefault(emptyList()).mapNotNull { name ->
        val v = values(HKLM, "$SERVICES\\$name")
        // Só o que o Windows liga sozinho (2) e roda como programa (0x10 e 0x20); os demais são drivers.
        if (v["Start"] != 2 || ((v["Type"] as? Int) ?: 0) and 0x30 == 0) return@mapNotNull null
        val (program, arguments) = split(v["ImagePath"] as? String ?: return@mapNotNull null)
        val library = if (program?.endsWith("\\svchost.exe", true) == true) text(HKLM, "$SERVICES\\$name\\Parameters", "ServiceDll")?.let(::expand) else null
        val title = (v["DisplayName"] as? String)?.takeUnless { it.startsWith("@") || it.isBlank() } ?: name
        item(StartupSource.SERVICE, title, library ?: program, if (library == null) arguments else "")
    }

    private fun values(root: WinReg.HKEY, key: String): Map<String, Any> =
        runCatching { if (Advapi32Util.registryKeyExists(root, key)) Advapi32Util.registryGetValues(root, key) else null }.getOrNull().orEmpty()

    private fun text(root: WinReg.HKEY, key: String, name: String): String? = (values(root, key).entries.firstOrNull { it.key.equals(name, true) }?.value as? String)?.takeIf { it.isNotBlank() }

    private fun approved(root: WinReg.HKEY, kind: String, name: String): Boolean {
        val mark = values(root, "$APPROVED\\$kind")[name] as? ByteArray ?: return true
        return mark.isEmpty() || mark[0].toInt() and 1 == 0
    }

    /** Liga ou desliga do mesmo jeito que o Gerenciador de Tarefas: dá para desfazer lá também. */
    fun setEnabled(item: StartupItem, enabled: Boolean) {
        require(item.switchable) { "Só o Windows pode mudar este item" }
        val key = APPROVED + if (item.source == StartupSource.FOLDER) "\\StartupFolder" else "\\Run"
        Advapi32Util.registryCreateKey(HKCU, key)
        Advapi32Util.registrySetBinaryValue(HKCU, key, item.name, mark(enabled, System.currentTimeMillis()))
    }

    /** 12 bytes: 2 = ligado; 3 = desligado, seguido da data em que foi desligado. */
    internal fun mark(enabled: Boolean, now: Long): ByteArray = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(if (enabled) 2 else 3).putLong(if (enabled) 0 else (now + EPOCH_1601) * 10_000).array()

    /** Separa o programa dos argumentos, inclusive quando o caminho tem espaços e veio sem aspas. */
    internal fun split(command: String): Pair<String?, String> {
        val text = expand(command.trim())
        if (text.isEmpty()) return null to ""
        if (text.startsWith("\"")) {
            val program = text.drop(1).substringBefore('"')
            return (resolve(program)?.path ?: program) to text.drop(1).substringAfter('"', "").trim()
        }
        val cuts = text.indices.filter { text[it] == ' ' } + text.length
        for (cut in cuts) resolve(text.substring(0, cut))?.let { return it.path to text.substring(cut).trim() }
        return text.substringBefore(' ') to text.substringAfter(' ', "").trim()
    }

    private fun expand(text: String): String {
        val named = Regex("%([^%]+)%").replace(text) { System.getenv(it.groupValues[1]) ?: it.value }.removePrefix("\\??\\")
        return if (named.startsWith("\\SystemRoot\\", true)) windows + named.drop("\\SystemRoot".length)
        else if (named.startsWith("system32\\", true)) "$windows\\$named" else named
    }

    /** Sem pasta no comando, o Windows procura nas dele. */
    private fun resolve(program: String): File? {
        val name = expand(program.trim().trim('"'))
        if (name.isEmpty() || name.any { it in "<>|*?" }) return null
        val places = if (File(name).isAbsolute) listOf(name) else if ('\\' in name || '/' in name) emptyList()
        else listOf("$windows\\System32\\$name", "$windows\\$name", "$windows\\System32\\WindowsPowerShell\\v1.0\\$name")
        return places.flatMap { listOf(it, "$it.exe") }.map(::File).firstOrNull { it.isFile }
    }

    private const val EPOCH_1601 = 11_644_473_600_000L

    private const val SCRIPT = "\$t=[char]9;function Limpo(\$v){([string]\$v) -replace '[\\t\\r\\n]+',' '};" +
        "\$w=New-Object -ComObject WScript.Shell;foreach(\$p in \$entrada){\$k=\$w.CreateShortcut(\$p);\$saida.Add(('L',\$p,(Limpo \$k.TargetPath),(Limpo \$k.Arguments)) -join \$t)};" +
        "\$s=New-Object -ComObject Schedule.Service;\$s.Connect();\$f=New-Object Collections.Stack;\$f.Push(\$s.GetFolder('\\'));" +
        "while(\$f.Count){\$d=\$f.Pop();foreach(\$x in \$d.GetFolders(0)){\$f.Push(\$x)};foreach(\$k in \$d.GetTasks(1)){if(\$k.Enabled){foreach(\$a in \$k.Definition.Actions){" +
        "if(\$a.Type -eq 0){\$saida.Add(('T',(Limpo \$k.Path),(Limpo \$a.Path),(Limpo \$a.Arguments)) -join \$t)}}}}}"
}
