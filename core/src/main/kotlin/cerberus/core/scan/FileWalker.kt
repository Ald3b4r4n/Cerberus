package cerberus.core.scan

import java.io.File
import java.io.IOException
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/**
 * Percorre pastas sem seguir atalhos (evita laços infinitos e sair da pasta escolhida) e sem
 * tocar em arquivos que só existem na nuvem, para não forçar o download deles.
 */
class FileWalker(private val excluded: List<File> = emptyList()) {

    fun walk(roots: List<File>, onSkip: (path: String, reason: String) -> Unit = { _, _ -> }): Sequence<File> = sequence {
        val blocked = excluded.map { it.absoluteFile.toPath().normalize() }
        val pending = ArrayDeque<Path>()
        for (root in roots) {
            pending.addLast(root.absoluteFile.toPath().normalize())
        }
        while (pending.isNotEmpty()) {
            val path = pending.removeLast()
            if (blocked.any(path::startsWith)) continue
            val attrs = try {
                Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (e: IOException) {
                onSkip(path.toString(), "Sem acesso")
                continue
            } catch (e: SecurityException) {
                onSkip(path.toString(), "Sem acesso")
                continue
            }
            when {
                attrs.isSymbolicLink -> Unit
                attrs.isDirectory -> if (!(attrs.isOther && isJunction(path))) {
                    try {
                        Files.newDirectoryStream(path).use { stream: DirectoryStream<Path> -> stream.forEach(pending::addLast) }
                    } catch (e: IOException) {
                        onSkip(path.toString(), "Sem acesso")
                    } catch (e: java.nio.file.DirectoryIteratorException) {
                        onSkip(path.toString(), "Sem acesso")
                    }
                }
                attrs.isRegularFile || attrs.isOther -> when {
                    isCloudOnly(path) -> onSkip(path.toString(), "Só na nuvem")
                    attrs.size() > 0 -> yield(path.toFile())
                }
            }
        }
    }

    private fun isJunction(path: Path): Boolean = try {
        path.toRealPath() != path.toRealPath(LinkOption.NOFOLLOW_LINKS)
    } catch (e: IOException) {
        true
    }

    private fun isCloudOnly(path: Path): Boolean {
        if (!WINDOWS) return false
        return try {
            val attrs = Files.getAttribute(path, "dos:attributes", LinkOption.NOFOLLOW_LINKS) as Int
            attrs and (OFFLINE or RECALL_ON_OPEN or RECALL_ON_DATA_ACCESS) != 0
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        val WINDOWS = System.getProperty("os.name").orEmpty().startsWith("Windows")
        const val OFFLINE = 0x1000
        const val RECALL_ON_OPEN = 0x40000
        const val RECALL_ON_DATA_ACCESS = 0x400000
    }
}
