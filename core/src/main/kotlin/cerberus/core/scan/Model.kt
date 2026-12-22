package cerberus.core.scan

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.serialization.Serializable

/** Camadas do motor, da mais barata para a mais cara. */
@Serializable
enum class Layer(val label: String) {
    TEST_FILE("Arquivo de teste"),
    HASH("Lista de hashes"),
    YARA("YARA-X"),
    CLAMAV("ClamAV"),
    APP_RISK("Análise do app"),
}

@Serializable
enum class Verdict { SUSPICIOUS, MALICIOUS }

@Serializable
data class Detection(
    val layer: Layer,
    val name: String,
    val verdict: Verdict,
    val detail: String? = null,
)

/** Algo que pode ser analisado: um arquivo no disco, um item dentro de um zip ou um conteúdo em memória. */
interface ScanTarget {
    /** Caminho mostrado ao usuário. Itens de um zip aparecem como `pacote.zip › item.exe`. */
    val path: String

    /** Tamanho real do conteúdo. Os motores decidem por ele o que ler: nunca informe um valor estimado. */
    val size: Long

    /** Arquivo real no disco, quando existe. */
    val file: File? get() = null

    fun open(): InputStream
}

class FileTarget(override val file: File) : ScanTarget {
    override val path: String = file.path
    override val size: Long = file.length()
    override fun open(): InputStream = file.inputStream()
}

class MemoryTarget(override val path: String, val bytes: ByteArray) : ScanTarget {
    override val size: Long get() = bytes.size.toLong()
    override fun open(): InputStream = bytes.inputStream()
}

/** Uma camada do motor. Precisa aceitar chamadas simultâneas. */
interface ScanEngine {
    val layer: Layer

    /** `false` quando a base ainda não foi carregada; a varredura pula a camada e avisa. */
    val ready: Boolean

    /** Lança exceção se não conseguir analisar: "não analisado" nunca pode virar "limpo". */
    fun scan(target: ScanTarget): List<Detection>
}

fun InputStream.sha256(): ByteArray {
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(1 shl 16)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        md.update(buf, 0, n)
    }
    return md.digest()
}

fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val out = StringBuilder(size * 2)
    for (b in this) out.append(digits[(b.toInt() shr 4) and 15]).append(digits[b.toInt() and 15])
    return out.toString()
}

fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "Hexadecimal com tamanho ímpar" }
    return ByteArray(length / 2) { i ->
        val hi = Character.digit(this[i * 2], 16)
        val lo = Character.digit(this[i * 2 + 1], 16)
        require(hi >= 0 && lo >= 0) { "Hexadecimal inválido" }
        (hi * 16 + lo).toByte()
    }
}
