package cerberus.core.quarantine

import cerberus.core.scan.Threat
import cerberus.core.scan.hexToBytes
import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class QuarantineItem(
    val id: String,
    val originalPath: String,
    val sha256: String,
    val size: Long,
    val threatName: String,
    val layer: String,
    val quarantinedAt: Long,
    /** Chave deste item. Serve para neutralizar o arquivo, não para guardar segredo. */
    val key: String,
)

class QuarantineException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Guarda ameaças de forma que não possam ser executadas nem lidas por engano, com opção de
 * restaurar. O original só é apagado depois que a cópia é relida e conferida.
 */
class Quarantine(private val dir: File, private val protectedPaths: ProtectedPaths) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val lock = Any()

    fun items(): List<QuarantineItem> = synchronized(lock) {
        dir.listFiles { f -> f.name.endsWith(META) }.orEmpty().mapNotNull { f ->
            runCatching { json.decodeFromString<QuarantineItem>(f.readText()) }.getOrNull()
                ?.takeIf { f.name == it.id + META && blob(it.id).isFile }
        }.sortedByDescending { it.quarantinedAt }
    }

    fun add(threat: Threat): QuarantineItem = synchronized(lock) {
        val source = File(threat.container ?: throw QuarantineException("Este item não é um arquivo do disco"))
        if (protectedPaths.contains(source)) {
            throw QuarantineException("Arquivo do sistema: o Cerberus não mexe nele. Procure ajuda antes de apagar.")
        }
        if (Files.isSymbolicLink(source.toPath()) || !source.isFile) throw QuarantineException("O arquivo não está mais lá")
        dir.mkdirs()

        val id = UUID.randomUUID().toString()
        val key = ByteArray(16).also(SecureRandom()::nextBytes)
        val sha: String
        try {
            source.inputStream().use { i -> encrypt(key, blob(id)).use { i.copyTo(it, BUFFER) } }
            sha = decrypt(key, blob(id)).use { it.sha256() }.toHex()
            // Se o arquivo é a própria ameaça (não um zip que a contém), ele não pode ter mudado desde a análise.
            if (threat.path == threat.container && sha != threat.sha256) {
                throw QuarantineException("O arquivo mudou depois da análise. Analise de novo.")
            }
        } catch (e: Exception) {
            blob(id).delete()
            throw e as? QuarantineException ?: QuarantineException("Não consegui copiar o arquivo: ${e.message}", e)
        }

        val item = QuarantineItem(
            id, source.absolutePath, sha, source.length(), threat.name,
            threat.detections.first().layer.label, System.currentTimeMillis(), key.toHex(),
        )
        val meta = File(dir, id + META)
        try {
            meta.writeText(json.encodeToString(QuarantineItem.serializer(), item))
            Files.delete(source.toPath())
        } catch (e: IOException) {
            meta.delete()
            blob(id).delete()
            throw QuarantineException("O arquivo está em uso ou protegido e continua no lugar", e)
        }
        item
    }

    /** Devolve o arquivo ao lugar de origem; se já houver outro com o mesmo nome, cria um novo nome. */
    fun restore(id: String): File = synchronized(lock) {
        val item = find(id)
        val original = File(item.originalPath)
        val parent = original.parentFile ?: throw QuarantineException("Pasta de origem inválida")
        if (!parent.isDirectory && !parent.mkdirs()) throw QuarantineException("A pasta de origem não existe mais")
        val temp = Files.createTempFile(parent.toPath(), ".cerberus-", ".tmp")
        try {
            val key = item.key.hexToBytes()
            decrypt(key, blob(id)).use { i -> Files.newOutputStream(temp).use { i.copyTo(it, BUFFER) } }
            if (Files.newInputStream(temp).use { it.sha256() }.toHex() != item.sha256) {
                throw QuarantineException("A cópia em quarentena está danificada")
            }
            val target = freeName(original)
            move(temp, target.toPath())
            discard(id)
            target
        } catch (e: QuarantineException) {
            throw e
        } catch (e: IOException) {
            throw QuarantineException("Não consegui restaurar: ${e.message}", e)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    /** Apaga de vez. */
    fun delete(id: String): Unit = synchronized(lock) {
        find(id)
        discard(id)
    }

    private fun find(id: String) = items().firstOrNull { it.id == id } ?: throw QuarantineException("Item não encontrado")

    private fun discard(id: String) {
        Files.deleteIfExists(blob(id).toPath())
        Files.deleteIfExists(File(dir, id + META).toPath())
    }

    private fun freeName(file: File): File {
        if (!file.exists()) return file
        for (n in 1..999) {
            val name = "${file.nameWithoutExtension} (restaurado $n)" + if (file.extension.isEmpty()) "" else ".${file.extension}"
            File(file.parentFile, name).let { if (!it.exists()) return it }
        }
        throw QuarantineException("Já existem cópias demais na pasta de origem")
    }

    private fun move(from: Path, to: Path) {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from, to)
        }
    }

    private fun blob(id: String) = File(dir, "$id.cbq")

    private fun cipher(mode: Int, key: ByteArray) = Cipher.getInstance("AES/CTR/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16)))
    }

    private fun encrypt(key: ByteArray, to: File) = CipherOutputStream(to.outputStream().buffered(BUFFER), cipher(Cipher.ENCRYPT_MODE, key))

    private fun decrypt(key: ByteArray, from: File): InputStream =
        CipherInputStream(from.inputStream().buffered(BUFFER), cipher(Cipher.DECRYPT_MODE, key))

    private companion object {
        const val META = ".json"
        const val BUFFER = 1 shl 16
    }
}
