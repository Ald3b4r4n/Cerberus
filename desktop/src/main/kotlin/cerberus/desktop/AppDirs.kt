package cerberus.desktop

import java.io.File

/**
 * Onde o Cerberus guarda base, quarentena e ajustes.
 *
 * Instalado fora do disco do sistema, os dados ficam em uma pasta ao lado do programa, para não
 * ocupar o disco C. Nunca dentro dela: o desinstalador, que também roda em toda atualização,
 * apaga a pasta do programa inteira e levaria a quarentena junto.
 * Instalado no disco do sistema, usa a pasta de dados do usuário.
 */
class AppDirs private constructor(val root: File) {
    val settings = File(root, "ajustes.json")
    val quarantine = File(root, "quarentena")
    val base = File(root, "base")
    val clamAv = File(root, "clamav")
    val temp = File(root, "tmp")
    val updates = File(root, "atualizacao")

    init {
        // Sobras de um download interrompido não têm utilidade na próxima abertura.
        temp.deleteRecursively()
        temp.mkdirs()
        updates.deleteRecursively()
        updates.mkdirs()
    }

    companion object {
        /** Pasta com as DLLs: recursos do instalador ou, em desenvolvimento, a da build. */
        val nativeDir: File? = listOfNotNull(
            System.getProperty("cerberus.nativos"),
            System.getProperty("compose.application.resources.dir"),
        ).map(::File).firstOrNull { File(it, "yara_x_capi.dll").isFile }

        /** Executável instalado; `null` ao rodar pelo Gradle. */
        val installedExe: File? = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.isFile }

        fun resolve(): AppDirs = AppDirs(
            choose(
                override = System.getProperty("cerberus.dados"),
                installDir = installedExe?.parentFile,
                systemDrive = System.getenv("SystemDrive") ?: "C:",
                localAppData = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
            ),
        )

        internal fun choose(override: String?, installDir: File?, systemDrive: String, localAppData: String): File = when {
            override != null -> File(override)
            installDir != null && !installDir.path.startsWith(systemDrive, ignoreCase = true) -> File(installDir.parentFile ?: installDir, installDir.name + "-dados")
            else -> File(localAppData, "Cerberus")
        }
    }
}
