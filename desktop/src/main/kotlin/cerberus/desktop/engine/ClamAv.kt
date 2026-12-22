package cerberus.desktop.engine

import cerberus.core.scan.Detection
import cerberus.core.scan.Layer
import cerberus.core.scan.ScanEngine
import cerberus.core.scan.ScanTarget
import cerberus.core.scan.Verdict
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/** Conversa com o `clamd` só por 127.0.0.1: o protocolo dele não tem senha nem criptografia. */
class ClamdClient(private val port: Int, private val timeoutMillis: Int = 120_000) {

    fun ping(): Boolean = try {
        command("PING") == "PONG"
    } catch (e: IOException) {
        false
    }

    fun shutdown() {
        runCatching { command("SHUTDOWN") }
    }

    /** Nome da assinatura encontrada ou `null` se o conteúdo está limpo. */
    fun scan(target: ScanTarget): String? {
        val reply = connect { socket ->
            val out = DataOutputStream(socket.getOutputStream().buffered(1 shl 16))
            out.write("zINSTREAM\u0000".toByteArray())
            target.open().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    out.writeInt(n)
                    out.write(buf, 0, n)
                }
            }
            out.writeInt(0)
            out.flush()
            readReply(socket)
        }
        return parse(reply)
    }

    private fun command(name: String): String = connect { socket ->
        socket.getOutputStream().apply { write("z$name\u0000".toByteArray()); flush() }
        readReply(socket)
    }

    private fun <T> connect(block: (Socket) -> T): T = Socket().use { s ->
        s.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), 3000)
        s.soTimeout = timeoutMillis
        block(s)
    }

    private fun readReply(socket: Socket): String {
        val out = ByteArrayOutputStream()
        val input = socket.getInputStream()
        while (out.size() < 4096) {
            val b = input.read()
            if (b <= 0) break
            out.write(b)
        }
        return out.toByteArray().decodeToString().trim()
    }

    companion object {
        fun parse(reply: String): String? = when {
            reply.endsWith(" FOUND") -> reply.removePrefix("stream: ").removeSuffix(" FOUND")
            reply == "stream: OK" -> null
            reply.contains("size limit exceeded") -> throw IOException("Grande demais")
            reply.isEmpty() -> throw IOException("O motor não respondeu")
            else -> throw IOException(reply.removeSuffix(" ERROR"))
        }
    }
}

/** Instala, atualiza e mantém o ClamAV como processo separado. É opcional: ocupa bastante memória. */
class ClamAvService(private val dir: File, private val temp: File) : ScanEngine, AutoCloseable {
    enum class State { NOT_INSTALLED, STOPPED, STARTING, RUNNING }

    private val program = File(dir, "programa")
    private val database = File(dir, "base")
    private val portFile = File(dir, "porta")
    private var process: Process? = null

    @Volatile private var client: ClamdClient? = null
    @Volatile var state: State = if (isInstalled()) State.STOPPED else State.NOT_INSTALLED
        private set

    override val layer = Layer.CLAMAV
    override val ready: Boolean get() = client != null

    override fun scan(target: ScanTarget): List<Detection> {
        val current = client ?: return emptyList()
        val name = current.scan(target) ?: return emptyList()
        // "PUA" são programas potencialmente indesejados, não malware confirmado.
        val verdict = if (name.startsWith("PUA.") || name.startsWith("Heuristics.")) Verdict.SUSPICIOUS else Verdict.MALICIOUS
        return listOf(Detection(Layer.CLAMAV, name, verdict))
    }

    private fun isInstalled() = File(program, "clamd.exe").isFile && database.listFiles().orEmpty().any { it.extension in setOf("cvd", "cld") }

    @Synchronized
    fun install(onStage: (String, Float?) -> Unit) {
        if (!File(program, "clamd.exe").isFile) {
            val zip = File(temp, "clamav.zip")
            try {
                Http.download(URL, zip, SHA256, 400L shl 20) { onStage("Baixando o ClamAV", it) }
                onStage("Extraindo o ClamAV", null)
                extract(zip)
            } finally {
                zip.delete()
            }
        }
        updateDatabase(onStage)
        if (!isInstalled()) throw IOException("A base do ClamAV não foi baixada")
        if (state == State.NOT_INSTALLED) state = State.STOPPED
    }

    /** A base só pode vir pelo FreshClam: o projeto proíbe outros meios e bloqueia quem usa. */
    @Synchronized
    fun updateDatabase(onStage: (String, Float?) -> Unit) {
        onStage("Atualizando a base do ClamAV", null)
        database.mkdirs()
        val conf = File(dir, "freshclam.conf").apply {
            writeText("DatabaseDirectory ${quoted(database)}\nDatabaseMirror database.clamav.net\nConnectTimeout 30\nReceiveTimeout 0\n")
        }
        val p = run("freshclam.exe", "--config-file=${conf.absolutePath}", "--stdout")
        val output = StringBuilder()
        val reader = Thread { p.inputStream.bufferedReader().forEachLine { if (output.length < 20_000) output.appendLine(it) } }.apply { isDaemon = true; start() }
        if (!p.waitFor(20, TimeUnit.MINUTES)) {
            p.destroyForcibly()
            throw IOException("A atualização do ClamAV demorou demais")
        }
        reader.join(2000)
        if (p.exitValue() != 0) {
            val text = output.toString()
            throw IOException(
                when {
                    "429" in text -> "O ClamAV pediu para esperar antes de baixar de novo. Tente mais tarde."
                    "403" in text -> "O servidor do ClamAV recusou o download"
                    else -> "O FreshClam falhou (código ${p.exitValue()})"
                },
            )
        }
    }

    @Synchronized
    fun start() {
        if (client != null) return
        if (!isInstalled()) throw IOException("O ClamAV não está instalado")
        // Reaproveita um motor que sobrou de um fechamento inesperado em vez de abrir outro.
        portFile.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()?.let { old ->
            ClamdClient(old, 3000).takeIf { it.ping() }?.let {
                client = ClamdClient(old)
                state = State.RUNNING
                return
            }
        }
        state = State.STARTING
        val port = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))).use { it.localPort }
        val clamTemp = File(dir, "tmp").apply { deleteRecursively(); mkdirs() }
        val conf = File(dir, "clamd.conf").apply {
            writeText(
                """
                TCPAddr 127.0.0.1
                TCPSocket $port
                DatabaseDirectory ${quoted(database)}
                TemporaryDirectory ${quoted(clamTemp)}
                StreamMaxLength 512M
                MaxFileSize 512M
                MaxScanSize 1024M
                MaxThreads 6
                AlertEncrypted no
                """.trimIndent() + "\n",
            )
        }
        val p = run("clamd.exe", "--config-file=${conf.absolutePath}")
        Thread { p.inputStream.use { it.copyTo(java.io.OutputStream.nullOutputStream()) } }.apply { isDaemon = true; start() }
        process = p
        portFile.writeText(port.toString())
        val probe = ClamdClient(port, 3000)
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3)
        while (!probe.ping()) {
            if (!p.isAlive || System.nanoTime() > deadline) {
                stop()
                throw IOException("O motor do ClamAV não iniciou")
            }
            Thread.sleep(500)
        }
        client = ClamdClient(port)
        state = State.RUNNING
    }

    @Synchronized
    fun stop() {
        val running = client
        client = null
        running?.shutdown()
        process?.let { if (!it.waitFor(5, TimeUnit.SECONDS)) it.destroyForcibly() }
        process = null
        portFile.delete()
        state = if (isInstalled()) State.STOPPED else State.NOT_INSTALLED
    }

    @Synchronized
    fun uninstall() {
        stop()
        dir.deleteRecursively()
        state = State.NOT_INSTALLED
    }

    override fun close() = stop()

    private fun run(exe: String, vararg args: String): Process =
        ProcessBuilder(listOf(File(program, exe).absolutePath) + args).directory(program).redirectErrorStream(true).start()

    private fun extract(zip: File) {
        val staging = File(dir, "programa-novo")
        staging.deleteRecursively()
        val base = staging.canonicalFile.toPath()
        ZipFile(zip).use { z ->
            for (e in z.entries()) {
                val name = e.name.substringAfter('/', "") // tira a pasta raiz do pacote
                if (e.isDirectory || name.isEmpty() || name.startsWith("UserManual") || name.endsWith(".pdb") || name.endsWith(".lib")) continue
                val out = File(staging, name)
                if (!out.canonicalFile.toPath().startsWith(base)) throw IOException("Pacote inválido")
                out.parentFile.mkdirs()
                z.getInputStream(e).use { i -> out.outputStream().use { i.copyTo(it) } }
            }
        }
        if (!File(staging, "clamd.exe").isFile) throw IOException("Pacote do ClamAV incompleto")
        program.deleteRecursively()
        if (!staging.renameTo(program)) throw IOException("Não consegui concluir a instalação do ClamAV")
    }

    private fun quoted(f: File) = "\"${f.absolutePath}\""

    private companion object {
        const val VERSION = "1.5.5"
        const val URL = "https://github.com/Cisco-Talos/clamav/releases/download/clamav-$VERSION/clamav-$VERSION.win.x64.zip"
        const val SHA256 = "90169f5e551010bfbd0208b50d9b2fa8988ef396cccbd46b0cc8cae03e22a4a4"
    }
}
