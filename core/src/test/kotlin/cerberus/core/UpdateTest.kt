package cerberus.core

import cerberus.core.update.*
import java.io.File
import java.security.SecureRandom
import java.util.zip.*
import kotlin.test.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class UpdateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val priv = ByteArray(32).also(SecureRandom()::nextBytes)
    private val pub = SignedPackage.publicKeyOf(priv)

    private fun pkg(version: Long = 5, key: ByteArray = priv): File {
        val data = File(tmp.newFolder(), "hashes.bin").apply { writeText("dados $version") }
        return File(tmp.newFolder(), "p.zip").also { SignedPackage.create(it, version, 1L, listOf(data), key) }
    }

    private fun rewrite(src: File, change: (String, ByteArray) -> Pair<String, ByteArray>?): File = File(tmp.newFolder(), "x.zip").also { out ->
        ZipFile(src).use { z ->
            ZipOutputStream(out.outputStream()).use { o ->
                z.entries().asSequence().forEach { e ->
                    change(e.name, z.getInputStream(e).readBytes())?.let { (n, b) -> o.putNextEntry(ZipEntry(n)); o.write(b); o.closeEntry() }
                }
            }
        }
    }

    private fun rejects(pkg: File, keys: List<ByteArray> = listOf(pub), newer: Long = 0) =
        assertFailsWith<InvalidPackageException> { SignedPackage.extract(pkg, tmp.newFolder(), keys, newer) }

    @Test fun `vetor oficial da RFC 8032`() {
        val k = SignedPackage.parseKey("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val expected = SignedPackage.parseKey("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        assertContentEquals(expected, SignedPackage.publicKeyOf(k))
    }

    @Test fun `aceita pacote valido`() {
        val out = tmp.newFolder()
        assertEquals(5, SignedPackage.extract(pkg(), out, listOf(ByteArray(32) { 1 }.let(SignedPackage::publicKeyOf), pub), 4).version)
        assertEquals("dados 5", File(out, "hashes.bin").readText())
    }

    @Test fun `recusa chave errada versao antiga e qualquer alteracao`() {
        rejects(pkg(key = ByteArray(32) { 9 }))
        rejects(pkg(), newer = 5)
        rejects(rewrite(pkg()) { n, b -> n to if (n == "hashes.bin") "dados X".toByteArray() else b })
        rejects(rewrite(pkg()) { n, b -> n to if (n == "manifesto.json") b.decodeToString().replace(":5", ":6").toByteArray() else b })
        rejects(rewrite(pkg()) { n, b -> if (n == "manifesto.sig") null else n to b })
        rejects(rewrite(pkg()) { n, b -> if (n == "hashes.bin") null else n to b })
        rejects(File(tmp.newFolder(), "lixo.zip").apply { writeText("nao sou zip") })
    }

    @Test fun `troca guarda a anterior e volta atras`() {
        val s = BaseStore(tmp.newFolder("base"))
        fun put(v: String) = s.install(InstalledBase(v, 1, "teste")) { File(it, "d").writeText(v) }
        put("1"); put("2"); put("3")
        assertEquals("3", s.file("d")!!.readText())
        assertEquals("2", s.rollBack().version)
        assertEquals("2", s.file("d")!!.readText())
        assertFalse(s.canRollBack())
    }

    @Test fun `base nova com erro nao toca na atual`() {
        val dir = tmp.newFolder("base")
        val s = BaseStore(dir)
        s.install(InstalledBase("1", 1, "t")) { File(it, "d").writeText("1") }
        assertFailsWith<IllegalStateException> { s.install(InstalledBase("2", 1, "t")) { File(it, "d").writeText("2"); error("regra invalida") } }
        assertEquals("1", s.installed()?.version)
        assertEquals("1", s.file("d")!!.readText())
        assertEquals(listOf("atual"), dir.list()!!.toList())
    }

    @Test fun `recupera de queda no meio da troca`() {
        val dir = tmp.newFolder("base")
        BaseStore(dir).install(InstalledBase("1", 1, "t")) { File(it, "d").writeText("1") }
        File(dir, "atual").renameTo(File(dir, "anterior"))
        assertEquals("1", BaseStore(dir).installed()?.version)
    }
}
