package cerberus.core.behavior

import kotlin.math.ln

data class BurstAlert(val files: Int, val encrypted: Int, val windowSeconds: Int, val samples: List<String>)

/**
 * Procura o padrão de um sequestro de arquivos: muitos arquivos diferentes regravados em
 * poucos segundos com conteúdo que parece criptografado.
 *
 * Só a quantidade não basta (extrair um zip também mexe em muitos arquivos), por isso a maioria
 * precisa ter ganhado conteúdo de alta entropia em formatos que normalmente não têm.
 */
class BurstDetector(
    private val windowMillis: Long = 20_000,
    private val minFiles: Int = 25,
    private val minEncryptedRatio: Double = 0.6,
) {
    private data class Event(val at: Long, val path: String, val encrypted: Boolean)

    private val events = ArrayDeque<Event>()
    private var silencedUntil = 0L

    @Synchronized
    fun onModified(path: String, looksEncrypted: Boolean, at: Long = System.currentTimeMillis()): BurstAlert? {
        while (events.isNotEmpty() && events.first().at < at - windowMillis) events.removeFirst()
        events.addLast(Event(at, path, looksEncrypted))
        if (at < silencedUntil) return null
        val latest = events.associateBy { it.path }.values
        val encrypted = latest.filter { it.encrypted }
        if (latest.size < minFiles || encrypted.size < latest.size * minEncryptedRatio) return null
        silencedUntil = at + windowMillis * 3
        return BurstAlert(latest.size, encrypted.size, (windowMillis / 1000).toInt(), encrypted.take(5).map { it.path })
    }

    companion object {
        /** Formatos que já nascem compactados: entropia alta neles é normal. */
        private val COMPRESSED = setOf(
            "zip", "7z", "rar", "gz", "xz", "bz2", "zst", "cab", "msi", "apk", "jar", "jpg", "jpeg", "png", "gif", "webp", "heic", "avif",
            "mp3", "m4a", "aac", "ogg", "opus", "flac", "mp4", "mkv", "mov", "avi", "webm", "pdf", "docx", "xlsx", "pptx", "odt", "ods", "epub", "exe", "dll",
        )

        /** Bits de informação por byte, de 0 (repetitivo) a 8 (indistinguível de aleatório). */
        fun entropy(sample: ByteArray): Double {
            if (sample.isEmpty()) return 0.0
            val counts = IntArray(256)
            for (b in sample) counts[b.toInt() and 0xFF]++
            var h = 0.0
            for (c in counts) if (c > 0) {
                val p = c.toDouble() / sample.size
                h -= p * ln(p)
            }
            return h / ln(2.0)
        }

        fun looksEncrypted(fileName: String, sample: ByteArray): Boolean {
            if (sample.size < 2048) return false
            val extension = fileName.substringAfterLast('.', "").lowercase()
            if (extension in COMPRESSED) return !hasKnownHeader(sample) && entropy(sample) > 7.6
            return entropy(sample) > 7.6
        }

        /** Um .jpg ou .zip criptografado perde a assinatura do início do arquivo. */
        private fun hasKnownHeader(b: ByteArray): Boolean {
            fun starts(vararg v: Int) = v.indices.all { (b[it].toInt() and 0xFF) == v[it] }
            return starts(0x50, 0x4B) || starts(0x37, 0x7A, 0xBC, 0xAF) || starts(0x52, 0x61, 0x72, 0x21) || starts(0x1F, 0x8B) ||
                starts(0xFD, 0x37, 0x7A) || starts(0x42, 0x5A, 0x68) || starts(0x28, 0xB5, 0x2F, 0xFD) || starts(0x4D, 0x53, 0x43, 0x46) ||
                starts(0xD0, 0xCF, 0x11, 0xE0) || starts(0xFF, 0xD8, 0xFF) || starts(0x89, 0x50, 0x4E, 0x47) || starts(0x47, 0x49, 0x46) ||
                starts(0x52, 0x49, 0x46, 0x46) || starts(0x49, 0x44, 0x33) || (starts(0xFF) && (b[1].toInt() and 0xE0) == 0xE0) ||
                starts(0x4F, 0x67, 0x67, 0x53) || starts(0x66, 0x4C, 0x61, 0x43) || starts(0x1A, 0x45, 0xDF, 0xA3) || starts(0x25, 0x50, 0x44, 0x46) ||
                starts(0x4D, 0x5A) || (b[4].toInt() == 0x66 && b[5].toInt() == 0x74 && b[6].toInt() == 0x79 && b[7].toInt() == 0x70)
        }
    }
}
