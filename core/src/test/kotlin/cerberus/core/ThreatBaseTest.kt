package cerberus.core

import cerberus.core.engine.ThreatBase
import cerberus.core.scan.FileTarget
import cerberus.core.scan.HashDatabase
import cerberus.core.scan.HashEngine
import cerberus.core.scan.MemoryTarget
import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import cerberus.core.update.SignedPackage
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** O caminho completo da base assinada, contra um GitHub de mentira em 127.0.0.1. */
class ThreatBaseTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = ByteArray(32) { 7 }
    private val pages = mutableMapOf<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val body = pages[x.requestURI.path]
            x.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
            body?.let { x.responseBody.write(it) }
            x.close()
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}"
    private val bad = "conteudo ruim".toByteArray()

    @AfterTest fun stop() = server.stop(0)

    private fun pack(version: Long, name: String, signWith: ByteArray?): ByteArray {
        val dir = tmp.newFolder()
        HashDatabase.write(File(dir, ThreatBase.HASHES), mapOf(bad.inputStream().sha256().toHex() to name))
        File(dir, ThreatBase.APPS).writeText("c\t${"ab".repeat(20)}\tEspia\np\tcom.espia\tEspia")
        File(dir, ThreatBase.NETWORK).writeText("203.0.113.9\tTeste")
        File(dir, ThreatBase.RULES).writeText("rule A { condition: true }")
        return File(tmp.newFolder(), "p.zip").also { SignedPackage.create(it, version, 1, dir.listFiles()!!.toList(), signWith) }.readBytes()
    }

    private fun publish(version: Long, body: ByteArray, announced: Long = version) {
        pages["/pacote"] = body
        pages["/repos/Ald3b4r4n/Cerberus/releases/tags/base"] = """{"tag_name":"base","assets":[{"name":"cerberus-base-$announced.zip","size":${body.size},
            "digest":"sha256:${body.inputStream().sha256().toHex()}","browser_download_url":"$url/pacote"}]}""".toByteArray()
    }

    private fun base(dir: File, bundled: ByteArray = pack(2026010100, "embutida", null), clean: List<File> = emptyList()) =
        ThreatBase(dir, tmp.newFolder(), null, HashEngine(), "teste", url, listOf(SignedPackage.publicKeyOf(key)), { bundled.inputStream() }, { clean })

    private fun ThreatBase.nameOfBad() = hashes.scan(MemoryTarget("x", bad)).singleOrNull()?.name

    @Test fun `comeca pela embutida e troca pela assinada`() {
        val dir = tmp.newFolder()
        val b = base(dir).apply { load() }
        assertEquals("embutida", b.nameOfBad())
        assertEquals("Teste", b.network.find("203.0.113.9"))
        assertEquals("App espião: Espia", b.apps.find("x", "AB".repeat(20))?.name)
        publish(2026010200, pack(2026010200, "nova", key))
        assertIs<ThreatBase.Result.Updated>(b.update())
        assertEquals("nova", b.nameOfBad())
        assertEquals(ThreatBase.Result.AlreadyLatest, b.update())
        // Reabrir não volta para a embutida, que é mais velha; um app mais novo traz a dele.
        assertEquals("nova", base(dir).apply { load() }.nameOfBad())
        assertEquals("do app novo", base(dir, pack(2026020100, "do app novo", null)).apply { load() }.nameOfBad())
    }

    @Test fun `recusa pacote sem assinatura, de outra chave ou com versao trocada e segue com a atual`() {
        val b = base(tmp.newFolder()).apply { load() }
        publish(2026010200, pack(2026010200, "falsa", null))
        assertFailsWith<IOException> { b.update() }
        publish(2026010200, pack(2026010200, "falsa", ByteArray(32) { 9 }))
        assertEquals("Assinatura inválida", assertFailsWith<IOException> { b.update() }.message)
        publish(2026010200, pack(2025010100, "antiga", key), announced = 2026010200)
        assertFailsWith<IOException> { b.update() }
        assertEquals("embutida", b.nameOfBad())
        assertEquals("2026010100", b.info().version)
    }

    @Test fun `recusa base que acusa arquivo limpo do sistema`() {
        val clean = tmp.newFile("sistema.dll").apply { writeBytes("biblioteca do sistema".toByteArray()) }
        val good = pack(2026010100, "embutida", null)
        val b = base(tmp.newFolder(), good, listOf(clean)).apply { load() }
        clean.writeBytes(bad)
        publish(2026010200, pack(2026010200, "nova", key))
        assertTrue("sistema.dll" in assertFailsWith<IOException> { b.update() }.message!!)
        assertEquals("2026010100", b.info().version)
        assertTrue(HashEngine().scan(FileTarget(clean)).isEmpty())
    }

    @Test fun `sem base publicada avisa em vez de fingir que esta em dia`() {
        val b = base(tmp.newFolder()).apply { load() }
        assertEquals("A base ainda não foi publicada", assertFailsWith<IOException> { b.update() }.message)
        assertNull(b.network.find("198.51.100.1"))
    }
}
