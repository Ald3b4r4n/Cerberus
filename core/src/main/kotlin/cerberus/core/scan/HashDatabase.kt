package cerberus.core.scan

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * Lista de SHA-256 conhecidos, em arquivo binário ordenado e lido em memória direta.
 * Um milhão de hashes ocupa cerca de 36 MB.
 *
 * Formato: "CBH1", total de nomes (int), nomes (UTF), total de registros (int),
 * registros de 36 bytes (hash + índice do nome) em ordem crescente.
 */
class HashDatabase private constructor(private val names: List<String>, private val records: ByteBuffer, val size: Int) {

    fun find(hash: ByteArray): String? {
        require(hash.size == HASH) { "Esperava um SHA-256" }
        var lo = 0
        var hi = size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compareAt(mid, hash)
            when {
                c < 0 -> lo = mid + 1
                c > 0 -> hi = mid - 1
                else -> return names[records.getInt(mid * RECORD + HASH)]
            }
        }
        return null
    }

    private fun compareAt(index: Int, hash: ByteArray): Int {
        val base = index * RECORD
        for (i in 0 until HASH) {
            val d = (records.get(base + i).toInt() and 0xFF) - (hash[i].toInt() and 0xFF)
            if (d != 0) return d
        }
        return 0
    }

    companion object {
        private const val HASH = 32
        private const val RECORD = 36
        private val MAGIC = "CBH1".toByteArray(Charsets.US_ASCII)
        private const val MAX_RECORDS = Int.MAX_VALUE / RECORD

        fun open(file: File): HashDatabase {
            val names: List<String>
            val count: Int
            val offset: Long
            val counter = CountingStream(file.inputStream().buffered())
            DataInputStream(counter).use { input ->
                val magic = ByteArray(4).also(input::readFully)
                require(magic.contentEquals(MAGIC)) { "Base de hashes em formato desconhecido" }
                val total = input.readInt()
                require(total in 0..1_000_000) { "Base de hashes corrompida" }
                names = List(total) { input.readUTF() }
                count = input.readInt()
                offset = counter.count
            }
            require(count in 0..MAX_RECORDS && file.length() == offset + count.toLong() * RECORD) { "Base de hashes corrompida" }
            // Lido para a memória direta: um arquivo mapeado não poderia ser substituído no Windows.
            val buffer = ByteBuffer.allocateDirect(count * RECORD)
            FileChannel.open(file.toPath(), StandardOpenOption.READ).use { ch ->
                ch.position(offset)
                while (buffer.hasRemaining()) check(ch.read(buffer) >= 0) { "Base de hashes truncada" }
            }
            for (i in 0 until count) require(buffer.getInt(i * RECORD + HASH) in names.indices) { "Base de hashes corrompida" }
            return HashDatabase(names, buffer, count)
        }

        /** Grava a base; hashes repetidos ficam com o primeiro nome. */
        fun write(file: File, entries: Map<String, String>) {
            val names = entries.values.distinct()
            val index = names.withIndex().associate { it.value to it.index }
            DataOutputStream(file.outputStream().buffered()).use { out ->
                out.write(MAGIC)
                out.writeInt(names.size)
                names.forEach(out::writeUTF)
                out.writeInt(entries.size)
                entries.mapKeys { it.key.lowercase() }.toSortedMap().forEach { (hex, name) ->
                    val hash = hex.hexToBytes()
                    require(hash.size == HASH) { "SHA-256 inválido: $hex" }
                    out.write(hash)
                    out.writeInt(index.getValue(name))
                }
            }
        }
    }
}

private class CountingStream(private val inner: java.io.InputStream) : java.io.InputStream() {
    var count = 0L
        private set

    override fun read(): Int = inner.read().also { if (it >= 0) count++ }
    override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it > 0) count += it }
    override fun close() = inner.close()
}

class HashEngine(@Volatile var database: HashDatabase? = null) : ScanEngine {
    override val layer = Layer.HASH
    override val ready get() = (database?.size ?: 0) > 0

    override fun scan(target: ScanTarget): List<Detection> {
        val db = database ?: return emptyList()
        val name = db.find(target.open().use { it.sha256() }) ?: return emptyList()
        return listOf(Detection(Layer.HASH, name, Verdict.MALICIOUS, "Arquivo idêntico a uma amostra conhecida"))
    }
}
