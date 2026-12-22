package cerberus.core.update

import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Versão MAJOR.MINOR.PATCH, tolerante a prefixo "v" e sufixos como "-debug". */
data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    override fun compareTo(other: SemVer) = compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)
    override fun toString() = "$major.$minor.$patch"

    companion object {
        fun parse(raw: String?): SemVer? {
            val core = raw?.trim()?.removePrefix("v")?.removePrefix("V")?.substringBefore('-')?.substringBefore('+') ?: return null
            val parts = core.split('.').map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
            if (parts.isEmpty() || parts.size > 3) return null
            return SemVer(parts[0], parts.getOrElse(1) { 0 }, parts.getOrElse(2) { 0 })
        }
    }
}

/** [sha256] é o que o próprio GitHub calculou ao receber o arquivo; pode faltar em releases antigas. */
data class ReleaseAsset(val name: String, val url: String, val size: Long, val sha256: String?)

data class TaggedRelease(val tag: String, val pageUrl: String, val notes: String, val assets: List<ReleaseAsset>)

data class ReleaseInfo(val version: SemVer, val pageUrl: String, val notes: String, val assets: List<ReleaseAsset>) {
    fun asset(predicate: (String) -> Boolean): ReleaseAsset? = assets.firstOrNull { predicate(it.name.lowercase()) }
}

/**
 * Consulta e baixa releases do GitHub, com o mesmo formato usado no Vortex e no Nephalem.
 * HttpURLConnection existe tanto no PC quanto no Android.
 */
class ReleaseClient(private val repo: String, private val userAgent: String, private val api: String = "https://api.github.com") {

    /** Última release publicada, ou `null` se ainda não houver nenhuma. */
    fun latest(): ReleaseInfo? = fetch("latest")?.let { r -> SemVer.parse(r.tag)?.let { ReleaseInfo(it, r.pageUrl, r.notes, r.assets) } }

    /** Uma release qualquer, sem exigir que a tag seja uma versão do app. Use "latest" ou "tags/nome". */
    fun fetch(which: String): TaggedRelease? {
        val conn = open("$api/repos/$repo/releases/$which")
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            if (conn.responseCode == 404) return null
            if (conn.responseCode == 403 || conn.responseCode == 429) throw IOException("O GitHub limitou as consultas; tente mais tarde")
            if (conn.responseCode !in 200..299) throw IOException("O GitHub respondeu ${conn.responseCode}")
            return parse(conn.inputStream.use { it.text() })
        } finally {
            conn.disconnect()
        }
    }

    /** Baixa e confere [asset]. Se algo falhar, [target] não fica no disco. */
    fun download(release: ReleaseInfo, asset: ReleaseAsset, target: File, isCancelled: () -> Boolean, onProgress: (Float?) -> Unit) =
        download(release.assets, asset, target, isCancelled, onProgress)

    fun download(published: List<ReleaseAsset>, asset: ReleaseAsset, target: File, isCancelled: () -> Boolean, onProgress: (Float?) -> Unit) {
        var done = false
        try {
            fetch(asset, target, isCancelled, onProgress)
            verify(published, asset, target)
            done = true
        } finally {
            if (!done) target.delete()
        }
    }

    private fun fetch(asset: ReleaseAsset, target: File, isCancelled: () -> Boolean, onProgress: (Float?) -> Unit) {
        target.parentFile?.mkdirs()
        val conn = open(asset.url)
        try {
            if (conn.responseCode !in 200..299) throw IOException("O download falhou (${conn.responseCode})")
            val total = asset.size.takeIf { it > 0 } ?: conn.contentLengthLong
            var received = 0L
            var last = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 17)
                    while (true) {
                        if (isCancelled()) throw kotlin.coroutines.cancellation.CancellationException("Cancelado")
                        val n = input.read(buffer)
                        if (n < 0) break
                        received += n
                        if (received > MAX_SIZE || (asset.size > 0 && received > asset.size)) throw IOException("O arquivo é maior que o publicado")
                        output.write(buffer, 0, n)
                        val now = System.nanoTime()
                        if (now - last > 100_000_000L) {
                            last = now
                            onProgress(if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else null)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Compara com o SHA-256 informado pelo GitHub e com o SHA256SUMS.txt da release.
     * Sem nenhum dos dois não há como conferir, e um arquivo não conferido nunca é instalado.
     */
    private fun verify(all: List<ReleaseAsset>, asset: ReleaseAsset, file: File) {
        val expected = listOfNotNull(asset.sha256, published(all, asset))
        if (expected.isEmpty()) throw IOException("A versão foi publicada sem SHA-256; sem conferir, não instalo")
        val actual = file.inputStream().use { it.sha256() }.toHex()
        if (expected.any { it != actual }) throw IOException("O arquivo baixado não confere com o publicado")
    }

    private fun published(all: List<ReleaseAsset>, asset: ReleaseAsset): String? {
        val sums = all.firstOrNull { it.name.equals("SHA256SUMS.txt", true) } ?: return null
        val conn = open(sums.url)
        val text = try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { it.text() }
        } finally {
            conn.disconnect()
        }
        return text.lines().map { it.trim().split(Regex("\\s+"), limit = 2) }
            .firstOrNull { it.size == 2 && it[1].trimStart('*').equals(asset.name, ignoreCase = true) }
            ?.get(0)?.lowercase()?.takeIf(HEX::matches)
    }

    private fun InputStream.text(): String {
        val bytes = readNBytesCompat(MAX_TEXT + 1)
        if (bytes.size > MAX_TEXT) throw IOException("Resposta grande demais")
        return bytes.toString(Charsets.UTF_8)
    }

    /** `InputStream.readNBytes` só existe no Android 13 ou mais novo. */
    private fun InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 14)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun open(url: String): HttpURLConnection {
        // O endereço vem da resposta do servidor: fora do servidor de teste, só HTTPS.
        if (!url.startsWith("https://") && !(api.startsWith("http://") && url.startsWith(api))) throw IOException("Endereço recusado: só HTTPS é aceito")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
        }
    }

    private fun parse(text: String): TaggedRelease {
        val dto = json.decodeFromString(ReleaseDto.serializer(), text)
        return TaggedRelease(
            tag = dto.tag,
            pageUrl = dto.page?.takeIf { it.startsWith("https://") } ?: "https://github.com/$repo/releases",
            notes = dto.body.orEmpty().trim(),
            assets = dto.assets.map { a -> ReleaseAsset(a.name, a.url, a.size, a.digest?.removePrefix("sha256:")?.lowercase()?.takeIf(HEX::matches)) },
        )
    }

    @Serializable
    private class ReleaseDto(
        @SerialName("tag_name") val tag: String,
        @SerialName("html_url") val page: String? = null,
        val body: String? = null,
        val assets: List<AssetDto> = emptyList(),
    )

    @Serializable
    private class AssetDto(val name: String, @SerialName("browser_download_url") val url: String, val size: Long = 0, val digest: String? = null)

    private companion object {
        const val MAX_TEXT = 4 shl 20
        const val MAX_SIZE = 1L shl 30
        val HEX = Regex("[0-9a-f]{64}")
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}
