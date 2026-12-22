package cerberus.core.scan

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

data class ArchiveLimits(
    val maxDepth: Int = 3,
    val maxEntries: Int = 20_000,
    val maxEntrySize: Long = 64L shl 20,
    val maxTotalSize: Long = 512L shl 20,
)

/**
 * Abre arquivos no formato zip (zip, jar, apk, docx…) e entrega os itens em memória, sem gravar
 * nada no disco. Os limites protegem contra "bombas de zip".
 */
class ArchiveExpander(private val limits: ArchiveLimits = ArchiveLimits()) {

    /** Devolve o motivo quando parte do conteúdo ficou sem análise; `null` se tudo foi visto. */
    fun expand(target: ScanTarget, visit: (MemoryTarget) -> Boolean): String? {
        val budget = Budget(limits.maxEntries, limits.maxTotalSize)
        return try {
            target.open().use { walk(target.path, it, 1, budget, visit) }
            budget.reason
        } catch (e: java.util.zip.ZipException) {
            "Compactado com senha ou danificado"
        } catch (e: java.io.EOFException) {
            "Compactado danificado"
        } catch (e: IllegalArgumentException) {
            "Compactado com nomes inválidos"
        }
    }

    private class Budget(var entries: Int, var bytes: Long) {
        var reason: String? = null
        var stop = false
    }

    private fun walk(parent: String, input: InputStream, depth: Int, budget: Budget, visit: (MemoryTarget) -> Boolean) {
        val zip = ZipInputStream(input.buffered(1 shl 16))
        while (!budget.stop) {
            val entry = zip.nextEntry ?: return
            if (entry.isDirectory) continue
            if (--budget.entries < 0) return budget.halt("Compactado com itens demais")
            val bytes = zip.readLimited(minOf(limits.maxEntrySize, budget.bytes))
            if (bytes == null) {
                if (budget.bytes <= limits.maxEntrySize) return budget.halt("Compactado grande demais")
                budget.reason = "Item grande demais dentro do compactado"
                continue
            }
            budget.bytes -= bytes.size
            val child = MemoryTarget("$parent › ${entry.name}", bytes)
            if (!visit(child)) return budget.halt(null)
            if (isZip(bytes)) {
                if (depth >= limits.maxDepth) budget.reason = "Compactado dentro de compactado em excesso"
                else walk(child.path, bytes.inputStream(), depth + 1, budget, visit)
            }
        }
    }

    private fun Budget.halt(why: String?) {
        stop = true
        if (why != null) reason = why
    }

    private fun InputStream.readLimited(max: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) return null
            out.write(buf, 0, n)
        }
    }

    companion object {
        fun isZip(head: ByteArray): Boolean =
            head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2].toInt() == 3 && head[3].toInt() == 4

        fun isZip(target: ScanTarget): Boolean {
            if (target.size < 22) return false
            if (target is MemoryTarget) return isZip(target.bytes)
            val head = ByteArray(4)
            return target.open().use { input ->
                var read = 0
                while (read < 4) {
                    val n = input.read(head, read, 4 - read)
                    if (n < 0) return false
                    read += n
                }
                isZip(head)
            }
        }
    }
}
