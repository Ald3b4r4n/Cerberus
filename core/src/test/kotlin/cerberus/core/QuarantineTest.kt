package cerberus.core

import cerberus.core.quarantine.*
import cerberus.core.scan.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class QuarantineTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun threat(f: File) = Threat(f.path, f.path, f.inputStream().use { it.sha256() }.toHex(), f.length(), listOf(Detection(Layer.YARA, "Teste", Verdict.MALICIOUS)))

    @Test fun `guarda neutralizado e restaura identico`() {
        val f = tmp.newFile("ruim.exe").apply { writeBytes(ByteArray(300_000) { (it * 7).toByte() }) }
        val original = f.readBytes()
        val dir = tmp.newFolder("q")
        val q = Quarantine(dir, ProtectedPaths(emptyList()))
        val item = q.add(threat(f))
        assertFalse(f.exists())
        val blob = dir.listFiles()!!.single { it.extension == "cbq" }.readBytes()
        assertFalse(blob.take(64) == original.take(64))
        assertEquals(item, Quarantine(dir, ProtectedPaths(emptyList())).items().single())
        assertEquals(f.absolutePath, q.restore(item.id).absolutePath)
        assertContentEquals(original, f.readBytes())
        assertTrue(q.items().isEmpty())
        assertTrue(dir.listFiles()!!.isEmpty())
        assertEquals(listOf("ruim.exe"), tmp.root.listFiles()!!.filter { it.isFile }.map { it.name })
    }

    @Test fun `restaurar nao sobrescreve arquivo novo`() {
        val f = tmp.newFile("a.txt").apply { writeText("ruim") }
        val q = Quarantine(tmp.newFolder("q"), ProtectedPaths(emptyList()))
        val item = q.add(threat(f))
        f.writeText("novo do usuario")
        assertEquals("a (restaurado 1).txt", q.restore(item.id).name)
        assertEquals("novo do usuario", f.readText())
    }

    @Test fun `recusa pasta protegida inclusive por caminho relativo`() {
        val win = tmp.newFolder("Windows", "System32")
        val f = File(win, "k.dll").apply { writeText("x") }
        val q = Quarantine(tmp.newFolder("q"), ProtectedPaths(listOf(win.parentFile)))
        assertFailsWith<QuarantineException> { q.add(threat(f)) }
        val twisted = File(tmp.root, "q/../Windows/System32/k.dll")
        assertFailsWith<QuarantineException> { q.add(threat(f).copy(path = twisted.path, container = twisted.path)) }
        assertTrue(f.exists())
    }

    @Test fun `arquivo alterado depois da analise nao e removido`() {
        val f = tmp.newFile("b.bin").apply { writeText("antes") }
        val t = threat(f)
        f.writeText("depois")
        val dir = tmp.newFolder("q")
        assertFailsWith<QuarantineException> { Quarantine(dir, ProtectedPaths(emptyList())).add(t) }
        assertEquals("depois", f.readText())
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun `copia danificada nao e restaurada`() {
        val f = tmp.newFile("c.bin").apply { writeText("conteudo") }
        val dir = tmp.newFolder("q")
        val q = Quarantine(dir, ProtectedPaths(emptyList()))
        val item = q.add(threat(f))
        dir.listFiles()!!.single { it.extension == "cbq" }.writeText("lixo")
        assertFailsWith<QuarantineException> { q.restore(item.id) }
        assertFalse(f.exists())
        assertEquals(1, q.items().size)
        q.delete(item.id)
        assertTrue(q.items().isEmpty())
    }

    @Test fun `atalho de pasta nao e seguido na varredura`() {
        val root = tmp.newFolder("raiz")
        val outside = tmp.newFolder("fora").also { File(it, "x.txt").writeText("x") }
        val link = File(root, "atalho")
        if (System.getProperty("os.name").startsWith("Windows")) {
            ProcessBuilder("cmd", "/c", "mklink", "/J", link.path, outside.path).start().waitFor()
        } else Files.createSymbolicLink(link.toPath(), outside.toPath())
        assertTrue(link.exists())
        assertEquals(0, FileWalker().walk(listOf(root)).count())
    }
}
