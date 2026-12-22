package cerberus.core.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class InstalledBase(val version: String, val installedAt: Long, val source: String)

/**
 * Guarda uma base de detecção com a versão anterior de reserva.
 *
 * A troca só acontece depois de [install] validar a base nova; se o app cair no meio, a próxima
 * leitura recupera a que estava em uso.
 */
class BaseStore(private val dir: File) {
    private val current = File(dir, "atual")
    private val previous = File(dir, "anterior")
    private val staging = File(dir, "nova")
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    fun installed(): InstalledBase? {
        recover()
        return read(current)
    }

    /** Abandona a base em uso e a de reserva. */
    @Synchronized
    fun clear() { dir.deleteRecursively() }

    fun file(name: String): File? = File(current, name).takeIf { it.isFile }

    @Synchronized
    fun canRollBack(): Boolean = read(previous) != null

    /**
     * [prepare] grava os arquivos na pasta recebida e lança exceção se algo não conferir;
     * nesse caso a base em uso não é tocada.
     */
    @Synchronized
    fun install(info: InstalledBase, prepare: (File) -> Unit) {
        recover()
        staging.deleteRecursively()
        if (!staging.mkdirs()) throw IOException("Não consegui criar a pasta da base")
        try {
            prepare(staging)
            File(staging, INFO).writeText(json.encodeToString(InstalledBase.serializer(), info))
            previous.deleteRecursively()
            if (current.exists()) move(current, previous)
            move(staging, current)
        } finally {
            staging.deleteRecursively()
            recover()
        }
    }

    /** Volta para a base anterior. A que apresentou problema é descartada. */
    @Synchronized
    fun rollBack(): InstalledBase {
        val info = read(previous) ?: throw IOException("Não há base anterior guardada")
        staging.deleteRecursively()
        if (current.exists()) move(current, staging)
        move(previous, current)
        staging.deleteRecursively()
        return info
    }

    private fun recover() {
        if (read(current) == null && read(previous) != null) {
            current.deleteRecursively()
            move(previous, current)
        }
    }

    private fun read(from: File): InstalledBase? = File(from, INFO).takeIf { it.isFile }?.let {
        runCatching { json.decodeFromString(InstalledBase.serializer(), it.readText()) }.getOrNull()
    }

    private fun move(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        const val INFO = "base.json"
    }
}
