package cerberus.desktop.update

import cerberus.core.update.ReleaseAsset
import cerberus.core.update.ReleaseInfo
import cerberus.core.update.UpdatePlatform
import cerberus.desktop.AppDirs
import cerberus.desktop.BuildInfo
import cerberus.desktop.system.PowerShell
import java.io.File

/** Troca a versão instalada pelo MSI novo, na mesma pasta, e abre o Cerberus de novo. */
class WindowsUpdates(override val folder: File, private val quit: () -> Unit) : UpdatePlatform {
    override val version: String = BuildInfo.VERSION

    /** Só a versão instalada se atualiza sozinha; rodando pelo Gradle não há o que substituir. */
    override fun pick(release: ReleaseInfo): ReleaseAsset? = if (AppDirs.installedExe == null) null else release.asset { it.endsWith("-windows.msi") }

    override fun install(file: File) {
        val exe = checkNotNull(AppDirs.installedExe) { "Disponível só na versão instalada" }
        ProcessBuilder(command(file, exe, ProcessHandle.current().pid())).directory(folder).start()
        quit()
    }

    companion object {
        /**
         * Espera o Cerberus fechar, instala na mesma pasta e abre de novo. Sem informar a pasta, o
         * instalador voltaria para a padrão, no disco C. Se a troca falhar com a versão antiga já
         * removida, tenta mais uma vez e, se não der, diz onde está o instalador.
         */
        internal fun command(msi: File, exe: File, pid: Long): List<String> {
            val script = listOf(
                "Wait-Process -Id $pid -Timeout 60 -ErrorAction SilentlyContinue",
                "\$programa=${PowerShell.quote(exe.path)}; \$instalador=${PowerShell.quote(msi.path)}; \$aspas=[char]34",
                "\$pedido='/i '+\$aspas+\$instalador+\$aspas+' /passive /norestart INSTALLDIR='+\$aspas+${PowerShell.quote(exe.parentFile.path)}+\$aspas",
                "foreach(\$vez in 1,2){ \$p=Start-Process msiexec.exe -Wait -PassThru -ArgumentList \$pedido; if(Test-Path -LiteralPath \$programa){ break } }",
                "if(Test-Path -LiteralPath \$programa){ Start-Process -FilePath \$programa } else { Add-Type -AssemblyName System.Windows.Forms; " +
                    "[void][Windows.Forms.MessageBox]::Show('A atualização não terminou. Abra este arquivo para instalar o Cerberus de novo: '+\$instalador,'Cerberus') }",
            ).joinToString("; ")
            return PowerShell.command(script, hidden = true)
        }
    }
}
