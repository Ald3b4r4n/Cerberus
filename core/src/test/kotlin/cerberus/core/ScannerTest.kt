package cerberus.core

import cerberus.core.scan.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ScannerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg items: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> items.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    private fun engine(kind: Layer, ready: Boolean = true, block: (ScanTarget) -> List<Detection>) = object : ScanEngine {
        override val layer = kind
        override val ready = ready
        override fun scan(target: ScanTarget) = block(target)
    }

    private fun marker(text: String, verdict: Verdict = Verdict.MALICIOUS, layer: Layer = Layer.YARA) = engine(layer) { t ->
        if (t.open().use { it.readBytes() }.decodeToString().contains(text)) listOf(Detection(layer, "Achado", verdict)) else emptyList()
    }

    @Test fun `eicar segue a regra oficial de tamanho e preenchimento`() {
        val e = TestFileEngine()
        val s = TestFileEngine.sample()
        assertEquals(68, s.size)
        assertEquals("275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f", s.inputStream().sha256().toHex())
        assertEquals(1, e.scan(MemoryTarget("a", s)).size)
        assertEquals(1, e.scan(MemoryTarget("a", s + "\r\n \t".toByteArray())).size)
        assertEquals(0, e.scan(MemoryTarget("a", s + "x".toByteArray())).size)
        assertEquals(0, e.scan(MemoryTarget("a", s + ByteArray(100) { 32 })).size)
        assertEquals(0, e.scan(MemoryTarget("a", " ".toByteArray() + s)).size)
    }

    @Test fun `acha ameaca dentro de zip dentro de zip`() {
        val inner = zip("ok.txt" to "nada".toByteArray(), "eicar.com" to TestFileEngine.sample())
        val r = Scanner(listOf(TestFileEngine())).scan(MemoryTarget("fora.zip", zip("dentro.zip" to inner)))
        assertEquals("fora.zip › dentro.zip › eicar.com", r.threat?.path)
        assertEquals(Verdict.MALICIOUS, r.threat?.verdict)
    }

    @Test fun `bomba de zip para no limite e avisa`() {
        val bomb = zip(*Array(10) { "z$it" to ByteArray(1_000_000) })
        var visited = 0
        val reason = ArchiveExpander(ArchiveLimits(maxEntrySize = 2_000_000, maxTotalSize = 3_000_000)).expand(MemoryTarget("b.zip", bomb)) { visited++; true }
        assertEquals(3, visited)
        assertEquals("Compactado grande demais", reason)
    }

    @Test fun `profundidade excessiva e informada`() {
        var z = zip("a" to byteArrayOf(1))
        repeat(5) { z = zip("n.zip" to z) }
        assertNotNull(Scanner(listOf(TestFileEngine())).scan(MemoryTarget("x.zip", z)).skipped)
    }

    @Test fun `zip corrompido nao derruba nem passa por limpo`() {
        val z = zip("a.bin" to ByteArray(5000) { (it * 31).toByte() }).also { b -> for (i in 60 until 400) b[i] = 0x55 }
        assertNotNull(Scanner(listOf(TestFileEngine())).scan(MemoryTarget("x.zip", z)).skipped)
    }

    @Test fun `falha de uma camada nao vira arquivo limpo nem esconde as outras`() {
        val broken = engine(Layer.CLAMAV) { throw IOException("desligado") }
        val clean = Scanner(listOf(broken)).scan(MemoryTarget("a", "x".toByteArray()))
        assertNull(clean.threat)
        assertEquals("ClamAV: desligado", clean.skipped)
        val hit = Scanner(listOf(broken, marker("mal"))).scan(MemoryTarget("a", "mal".toByteArray()))
        assertEquals("Achado", hit.threat?.name)
    }

    @Test fun `suspeito continua para as proximas camadas e malicioso interrompe`() {
        var called = 0
        val last = engine(Layer.CLAMAV) { called++; emptyList() }
        Scanner(listOf(marker("s", Verdict.SUSPICIOUS), last)).scan(MemoryTarget("a", "s".toByteArray()))
        assertEquals(1, called)
        Scanner(listOf(marker("s"), last)).scan(MemoryTarget("a", "s".toByteArray()))
        assertEquals(1, called)
    }

    @Test fun `base de hashes grava le e encontra`() {
        val f = tmp.newFile("h.bin")
        val known = "conteudo".toByteArray()
        val hex = known.inputStream().sha256().toHex()
        val others = (0 until 5000).associate { i -> "f$i".byteInputStream().sha256().toHex() to "Familia${i % 7}" }
        HashDatabase.write(f, others + (hex.uppercase() to "Trojan.Teste"))
        val db = HashDatabase.open(f)
        assertEquals(5001, db.size)
        assertEquals("Trojan.Teste", db.find(hex.hexToBytes()))
        assertTrue(others.all { (h, n) -> db.find(h.hexToBytes()) == n })
        assertNull(db.find(ByteArray(32)))
        assertNull(db.find(ByteArray(32) { -1 }))
        assertEquals("Trojan.Teste", HashEngine(db).scan(MemoryTarget("a", known)).single().name)
        f.writeBytes(f.readBytes().dropLast(3).toByteArray())
        assertFailsWith<IllegalArgumentException> { HashDatabase.open(f) }
    }

    @Test fun `varre pastas conta tudo e respeita exclusoes`() = runBlocking {
        val root = tmp.newFolder("raiz")
        repeat(300) { File(root, "p${it % 9}/f$it.txt").apply { parentFile.mkdirs() }.writeText(if (it == 123) "ruim" else "ok $it") }
        File(root, "vazio.txt").createNewFile()
        val vault = File(root, "cofre").apply { mkdirs() }.also { File(it, "x").writeText("ruim") }
        val progress = MutableStateFlow(ScanProgress())
        Scanner(listOf(marker("ruim"))).scan(listOf(root), FileWalker(listOf(vault)), progress)
        val p = progress.value
        assertEquals(300, p.scanned)
        assertEquals(300L, p.total)
        assertEquals(listOf("f123.txt"), p.threats.map { File(it.path).name })
        assertFalse(p.running || p.cancelled)
        assertEquals(1f, p.fraction)
    }

    @Test fun `cancelar encerra e marca como cancelada`() = runBlocking {
        val root = tmp.newFolder("lento")
        repeat(200) { File(root, "f$it").writeText("x") }
        val progress = MutableStateFlow(ScanProgress())
        val slow = engine(Layer.YARA) { Thread.sleep(20); emptyList() }
        val job = launch { Scanner(listOf(slow), workers = 2).scan(listOf(root), FileWalker(), progress) }
        while (progress.value.scanned < 4) kotlinx.coroutines.delay(5)
        job.cancel(); job.join()
        assertTrue(progress.value.cancelled)
        assertTrue(progress.value.scanned < 200)
    }

    @Test fun `etapas seguem a ordem e somam no mesmo andamento`() = runBlocking {
        val a = tmp.newFolder("a").also { File(it, "1").writeText("ruim") }
        val b = tmp.newFolder("b").also { d -> repeat(3) { File(d, "$it").writeText("ok") } }
        val progress = MutableStateFlow(ScanProgress())
        val order = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val spy = engine(Layer.YARA) { t -> order += File(t.path).parentFile.name; emptyList() }
        Scanner(listOf(spy, marker("ruim")), workers = 1).scanStages(listOf(ScanStage("primeira", listOf(a)), ScanStage("segunda", listOf(b))), FileWalker(), progress)
        assertEquals(listOf("a", "b", "b", "b"), order.toList())
        assertEquals(4L to 4L, progress.value.let { it.scanned to it.total })
        assertEquals(1, progress.value.threats.size)
        assertNull(progress.value.stage)
    }

    @Test fun `autoteste mostra camada sem base e camada que falha`() {
        val r = SelfTest(listOf(TestFileEngine(), HashEngine(), engine(Layer.YARA) { emptyList() })).run()
        assertEquals(listOf(true, false, false), r.map { it.passed })
    }
}
