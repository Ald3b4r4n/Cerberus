package cerberus.core.update

import cerberus.core.scan.hexToBytes
import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

@Serializable
data class PackagedFile(val name: String, val size: Long, val sha256: String)

@Serializable
data class Manifest(val format: Int, val version: Long, val createdAt: Long, val files: List<PackagedFile>)

class InvalidPackageException(message: String) : IOException(message)

/**
 * Pacote de base assinado com Ed25519: um zip com `manifesto.json`, `manifesto.sig` e os arquivos.
 * A assinatura cobre os bytes exatos do manifesto, e o manifesto cobre cada arquivo por SHA-256.
 *
 * Usa o Bouncy Castle porque o Android só tem Ed25519 próprio a partir da versão 13.
 */
object SignedPackage {
    private const val MANIFEST = "manifesto.json"
    private const val SIGNATURE = "manifesto.sig"
    private const val FORMAT = 1
    private const val MAX_MANIFEST = 1L shl 20
    private const val MAX_FILE = 512L shl 20
    private val NAME = Regex("[a-z0-9][a-z0-9._-]{0,63}")
    private val json = Json { ignoreUnknownKeys = true }

    /** Sem [privateKey] o pacote sai sem assinatura, e só serve para ir dentro do app. */
    fun create(output: File, version: Long, createdAt: Long, files: List<File>, privateKey: ByteArray?) {
        val entries = files.map { f ->
            require(NAME.matches(f.name)) { "Nome inválido no pacote: ${f.name}" }
            PackagedFile(f.name, f.length(), f.inputStream().use { it.sha256() }.toHex())
        }
        val manifest = json.encodeToString(Manifest.serializer(), Manifest(FORMAT, version, createdAt, entries)).toByteArray()
        val signature = if (privateKey == null) null else Ed25519Signer().run {
            init(true, Ed25519PrivateKeyParameters(privateKey, 0))
            update(manifest, 0, manifest.size)
            generateSignature()
        }
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            fun put(name: String, write: () -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                write()
                zip.closeEntry()
            }
            put(MANIFEST) { zip.write(manifest) }
            if (signature != null) put(SIGNATURE) { zip.write(signature) }
            files.forEach { f -> put(f.name) { f.inputStream().use { it.copyTo(zip) } } }
        }
    }

    /** Lê só o manifesto de um pacote que veio dentro do app, já coberto pela assinatura do próprio app. */
    fun peekBundled(pkg: File): Manifest = ZipFile(pkg).use { json.decodeFromString(Manifest.serializer(), it.read(MANIFEST, MAX_MANIFEST).decodeToString()) }

    /**
     * Confere assinatura, versão e cada arquivo antes de deixar algo em [into].
     * Sem [trustedKeys] a assinatura não é conferida: só para o pacote que veio dentro do app.
     */
    fun extract(pkg: File, into: File, trustedKeys: List<ByteArray>?, newerThan: Long): Manifest {
        try {
            ZipFile(pkg).use { zip ->
                val manifestBytes = zip.read(MANIFEST, MAX_MANIFEST)
                // Nada do manifesto é interpretado antes de a assinatura conferir.
                if (trustedKeys != null && zip.read(SIGNATURE, 64).let { s -> trustedKeys.none { verify(it, manifestBytes, s) } }) throw InvalidPackageException("Assinatura inválida")
                val manifest = json.decodeFromString(Manifest.serializer(), manifestBytes.decodeToString())
                if (manifest.format != FORMAT) throw InvalidPackageException("Atualize o Cerberus para usar esta base")
                if (manifest.version <= newerThan) throw InvalidPackageException("A base recebida não é mais nova que a atual")
                into.mkdirs()
                for (f in manifest.files) {
                    if (!NAME.matches(f.name) || f.size !in 0..MAX_FILE) throw InvalidPackageException("Arquivo inválido no pacote")
                    val out = File(into, f.name)
                    val entry = zip.getEntry(f.name) ?: throw InvalidPackageException("Pacote incompleto")
                    zip.getInputStream(entry).use { i -> out.outputStream().use { copyExactly(i, it, f.size) } }
                    if (out.inputStream().use { it.sha256() }.toHex() != f.sha256) throw InvalidPackageException("Arquivo alterado no pacote: ${f.name}")
                }
                return manifest
            }
        } catch (e: java.util.zip.ZipException) {
            throw InvalidPackageException("Pacote danificado")
        } catch (e: kotlinx.serialization.SerializationException) {
            throw InvalidPackageException("Manifesto inválido")
        }
    }

    private fun verify(publicKey: ByteArray, data: ByteArray, signature: ByteArray): Boolean = signature.size == 64 &&
        Ed25519Signer().run {
            init(false, Ed25519PublicKeyParameters(publicKey, 0))
            update(data, 0, data.size)
            verifySignature(signature)
        }

    private fun ZipFile.read(name: String, max: Long): ByteArray {
        val entry = getEntry(name) ?: throw InvalidPackageException("Pacote incompleto")
        val out = java.io.ByteArrayOutputStream()
        getInputStream(entry).use { i ->
            val buf = ByteArray(8192)
            while (true) {
                val n = i.read(buf)
                if (n < 0) break
                if (out.size() + n > max) throw InvalidPackageException("Pacote inválido")
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun copyExactly(input: java.io.InputStream, output: java.io.OutputStream, size: Long) {
        val buf = ByteArray(1 shl 16)
        var left = size
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            left -= n
            if (left < 0) throw InvalidPackageException("Arquivo maior que o declarado")
            output.write(buf, 0, n)
        }
        if (left != 0L) throw InvalidPackageException("Arquivo menor que o declarado")
    }

    fun publicKeyOf(privateKey: ByteArray): ByteArray = Ed25519PrivateKeyParameters(privateKey, 0).generatePublicKey().encoded

    fun parseKey(hex: String): ByteArray = hex.trim().hexToBytes().also { require(it.size == 32) { "Chave Ed25519 inválida" } }
}
