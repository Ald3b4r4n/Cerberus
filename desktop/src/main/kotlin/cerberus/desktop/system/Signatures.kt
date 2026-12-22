package cerberus.desktop.system

import cerberus.core.startup.Signature
import cerberus.core.startup.Trust
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Confere a assinatura digital com o próprio Windows, inclusive a das peças dele (que ficam em catálogos). */
object Signatures {
    private data class Seen(val size: Long, val modified: Long, val signature: Signature)

    private val cache = ConcurrentHashMap<String, Seen>()
    private val unknown = Signature(Trust.UNKNOWN)

    /** O que o Windows não conseguir conferir volta como [Trust.UNKNOWN], nunca como válido. */
    fun of(files: Collection<File>): Map<File, Signature> {
        val wanted = files.distinctBy { it.path.lowercase() }
        val missing = wanted.filter { it.isFile && cached(it) == null }
        for (part in missing.chunked(120)) {
            val stamp = part.associateWith { it.length() to it.lastModified() }
            val byPath = part.associateBy { it.path.lowercase() }
            val lines = try {
                PowerShell.run(SCRIPT, part.map { it.path })
            } catch (e: IOException) {
                continue
            }
            for (line in lines) {
                val (path, status, system, signer) = line.split('\t', limit = 4).takeIf { it.size == 4 } ?: continue
                val file = byPath[path.lowercase()] ?: continue
                val (size, modified) = stamp.getValue(file)
                cache[file.path.lowercase()] = Seen(size, modified, Signature(trustOf(status), signer.trim().ifEmpty { null }, system == "1"))
            }
        }
        return files.associateWith { cached(it) ?: unknown }
    }

    fun of(file: File): Signature = of(listOf(file)).getValue(file)

    private fun cached(file: File): Signature? =
        cache[file.path.lowercase()]?.takeIf { it.size == file.length() && it.modified == file.lastModified() }?.signature

    internal fun trustOf(status: String): Trust = when (status) {
        "Valid" -> Trust.VALID
        "NotSigned" -> Trust.UNSIGNED
        "HashMismatch" -> Trust.TAMPERED
        else -> Trust.UNKNOWN
    }

    private const val SCRIPT = "foreach(\$p in \$entrada){\$s=Get-AuthenticodeSignature -LiteralPath \$p;\$c='';" +
        "if(\$s.SignerCertificate){\$c=\$s.SignerCertificate.GetNameInfo('SimpleName',\$false)};" +
        "\$saida.Add((\$p,[string]\$s.Status,[string][int][bool]\$s.IsOSBinary,\$c) -join [char]9)}"
}
