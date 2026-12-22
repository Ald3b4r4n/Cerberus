package cerberus.desktop

import cerberus.core.scan.*
import cerberus.core.engine.*
import java.io.File
import kotlin.test.*
import kotlin.time.measureTimedValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class YaraXTest {
    @get:Rule val tmp = TemporaryFolder()
    private val native = File(System.getProperty("cerberus.nativos"))
    private val engine by lazy { YaraXEngine(File(native, "yara_x_capi.dll").absolutePath) }

    @AfterTest fun close() = engine.close()

    private val simple = """
        rule Familia_Teste { meta: score = 80 description = "Descrição com acento" strings: ${'$'}a = "carga-maliciosa" condition: ${'$'}a }
        rule SUSP_Indicio { meta: score = 90 strings: ${'$'}a = "indicio" condition: ${'$'}a }
        rule Fraca { meta: score = 40 strings: ${'$'}a = "fraca" condition: ${'$'}a }
    """.toByteArray()

    @Test fun `compila serializa e detecta em memoria e em arquivo com acento no nome`() {
        engine.use(engine.deserialize(engine.compile(simple).use { it.serialize() }))
        assertEquals(3, engine.ruleCount)
        val hit = engine.scan(MemoryTarget("m", "xx carga-maliciosa indicio".toByteArray()))
        assertEquals(listOf("Familia_Teste", "SUSP_Indicio"), hit.map { it.name })
        assertEquals(listOf(Verdict.MALICIOUS, Verdict.SUSPICIOUS), hit.map { it.verdict })
        assertEquals("Descrição com acento", hit.first().detail)
        val f = tmp.newFile("relatório ção.txt").apply { writeText("fraca") }
        assertEquals(Verdict.SUSPICIOUS, engine.scan(FileTarget(f)).single().verdict)
        assertTrue(engine.scan(MemoryTarget("m", ByteArray(0))).isEmpty())
    }

    @Test fun `regra invalida nao derruba as validas e base vazia e recusada`() {
        engine.compile("rule Boa { condition: true } rule Ruim { condition: inexistente }".toByteArray()).use { assertEquals(1, it.count) }
        assertFailsWith<YaraXException> { engine.compile("isto nao e yara".toByteArray()) }
        assertFailsWith<YaraXException> { engine.deserialize(ByteArray(100)) }
    }

    @Test fun `arquivo inexistente gera erro em vez de limpo`() {
        engine.use(engine.compile(simple))
        assertFailsWith<YaraXException> { engine.scan(FileTarget(File(tmp.root, "sumiu.bin"))) }
    }

    @Test fun `troca de regras durante varredura simultanea`() {
        engine.use(engine.compile(simple))
        val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val threads = List(4) {
            Thread {
                try {
                    repeat(200) { check(engine.scan(MemoryTarget("m", "carga-maliciosa".toByteArray())).size == 1) }
                } catch (e: Throwable) { errors += e }
            }.apply { start() }
        }
        repeat(20) { engine.use(engine.compile(simple)) }
        threads.forEach { it.join() }
        assertTrue(errors.isEmpty(), errors.toString())
    }

    private fun base(dir: File, engine: YaraXEngine? = this.engine) =
        ThreatBase(dir, tmp.newFolder(), engine, HashEngine(), "teste", trustedKeys = emptyList(), cleanSamples = WindowsShell::cleanSamples)

    /** A base que vai dentro do app: instala, reabre, detecta por duas camadas e não acusa o Windows. */
    @Test fun `base que vem no app`() = runBlocking {
        val dir = tmp.newFolder("base")
        val first = base(dir)
        println("instalação=${measureTimedValue { first.load() }.duration}")
        val info = first.info()
        println(info)
        assertTrue(info.rules > 5000 && info.hashes > 10_000 && info.apps > 1000 && info.addresses > 1000)
        val again = base(dir)
        println("carga=${measureTimedValue { again.load() }.duration}")
        assertEquals(info, again.info())
        assertTrue(SelfTest(listOf(again.hashes, engine)).run().all { it.passed })
        assertEquals("Cerberus_Teste_EICAR", engine.scan(MemoryTarget("e", TestFileEngine.sample())).single().name)

        val known = "2f3bc9ebe8c249f0416f5b0367f34b4b8f6aaa7d351dc5b4912fe2558491b6b7"
        assertEquals("App espião: 1TopSpy", again.hashes.database!!.find(known.hexToBytes()))
        assertEquals(Verdict.MALICIOUS, again.apps.find("qualquer.nome", "7F5C0D54A813BA9B87A91420CA2C3DE5E7948F09")?.verdict)
        assertEquals(Verdict.SUSPICIOUS, again.apps.find("com.topspy", "00")?.verdict)
        assertNull(again.apps.find("com.exemplo.normal", "61ED377E85D386A8DFEE6B864BD85B0BFAA5AF81"), "a chave de teste do Android é pública")
        assertNull(again.network.find("8.8.8.8"))

        val sys = File(System.getenv("SystemRoot"), "System32")
        val sample = sys.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("exe", "dll") }!!.sortedBy { it.name }.filterIndexed { i, _ -> i % 6 == 0 }.take(700)
        val progress = MutableStateFlow(ScanProgress())
        val (_, time) = measureTimedValue { Scanner(listOf(TestFileEngine(), again.hashes, engine)).scan(sample, FileWalker(), progress) }
        val p = progress.value
        println("windows: ${p.scanned} arquivos, ${p.bytes shr 20} MB em $time, não analisados=${p.skippedCount} ${p.skipped.take(3)}")
        p.threats.forEach { println("  ${it.verdict} ${it.path} ${it.detections.map { d -> d.name }}") }
        assertTrue(p.threats.none { it.verdict == Verdict.MALICIOUS }, "Falso positivo grave em arquivo do Windows")
    }

    /** Busca de verdade no YARA Forge: as regras trocam, o resto da base fica, e dá para voltar. */
    @Test fun `renova so as regras quando nao ha chave do projeto`() {
        val b = base(tmp.newFolder("base2"))
        b.load()
        val before = b.info()
        val updated = assertIs<ThreatBase.Result.Updated>(b.update()).info
        println("regras novas: ${updated.version}, ${updated.rules}")
        assertTrue("+" in updated.version!! && updated.rules > 5000)
        assertEquals(before.hashes, updated.hashes)
        assertEquals(ThreatBase.Result.AlreadyLatest, b.update())
        b.rollBack()
        assertEquals(before.version, b.info().version)
        assertTrue(SelfTest(listOf(b.hashes, engine)).run().all { it.passed })
    }
}
