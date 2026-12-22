package cerberus.desktop

import cerberus.core.scan.*
import cerberus.desktop.engine.ClamdClient
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.*

/** Servidor que fala o protocolo do clamd, para testar o cliente sem o ClamAV instalado. */
class ClamdClientTest {
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    @Volatile private var override: String? = null

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) try {
                server.accept().use { s ->
                    val input = DataInputStream(s.getInputStream())
                    val cmd = generateSequence { input.readByte().toInt().takeIf { it != 0 }?.toChar() }.joinToString("")
                    val reply = if (cmd == "zPING") "PONG" else {
                        val data = generateSequence { input.readInt().takeIf { it > 0 }?.let { n -> ByteArray(n).also(input::readFully) } }.fold(ByteArray(0)) { a, b -> a + b }
                        override ?: if (data.contentEquals(TestFileEngine.sample())) "stream: Win.Test.EICAR_HDB-1 FOUND" else "stream: OK"
                    }
                    s.getOutputStream().write("$reply\u0000".toByteArray())
                }
            } catch (_: IOException) { }
        }
    }

    @AfterTest fun stop() = server.close()

    @Test fun `protocolo instream`() {
        val c = ClamdClient(server.localPort)
        assertTrue(c.ping())
        assertEquals("Win.Test.EICAR_HDB-1", c.scan(MemoryTarget("e", TestFileEngine.sample())))
        assertNull(c.scan(MemoryTarget("g", ByteArray(300_000) { it.toByte() })))
        assertNull(c.scan(MemoryTarget("v", ByteArray(0))))
        override = "INSTREAM size limit exceeded. ERROR"
        assertFailsWith<IOException> { c.scan(MemoryTarget("g", ByteArray(10))) }
        override = ""
        assertFailsWith<IOException> { c.scan(MemoryTarget("g", ByteArray(10))) }
    }

    @Test fun `motor desligado`() {
        val port = ServerSocket(0).use { it.localPort }
        assertFalse(ClamdClient(port, 500).ping())
        assertFailsWith<IOException> { ClamdClient(port, 500).scan(MemoryTarget("a", ByteArray(1))) }
    }
}
