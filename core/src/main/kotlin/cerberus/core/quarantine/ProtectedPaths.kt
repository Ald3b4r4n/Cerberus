package cerberus.core.quarantine

import java.io.File
import java.nio.file.Path

/** Pastas em que o Cerberus nunca mexe: apagar algo ali pode impedir o sistema de iniciar. */
class ProtectedPaths(roots: List<File>) {
    private val roots: List<Path> = roots.map { it.toPath().toAbsolutePath().normalize() }

    fun contains(file: File): Boolean {
        val lexical = file.toPath().toAbsolutePath().normalize()
        // O caminho real pega nomes curtos (PROGRA~1) e atalhos que levem a uma pasta protegida.
        val real = runCatching { lexical.toRealPath() }.getOrDefault(lexical)
        return roots.any { lexical.startsWith(it) || real.startsWith(it) }
    }

    companion object {
        fun windows(env: Map<String, String> = System.getenv()): ProtectedPaths {
            val drive = env["SystemDrive"] ?: "C:"
            return ProtectedPaths(listOf(File(env["SystemRoot"] ?: "$drive\\Windows"), File("$drive\\Boot"), File("$drive\\Recovery"), File("$drive\\EFI")))
        }
    }
}
