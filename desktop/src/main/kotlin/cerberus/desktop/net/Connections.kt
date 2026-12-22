package cerberus.desktop.net

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.File
import java.net.InetAddress

data class ProgramTraffic(
    val program: File,
    val connections: Int,
    val remotes: List<String>,
    /** Endereços denunciados com que ele conversa, e o motivo de cada um. */
    val reported: Map<String, String> = emptyMap(),
)

/** Quem está conversando com a internet agora, por programa. Não exige administrador. */
object Connections {
    @Suppress("FunctionName")
    private interface IpHelper : StdCallLibrary {
        fun GetExtendedTcpTable(table: Pointer?, size: IntByReference, order: Boolean, family: Int, tableClass: Int, reserved: Int): Int
    }

    private val api by lazy { Native.load("iphlpapi", IpHelper::class.java) }
    private const val AF_INET = 2
    private const val AF_INET6 = 23
    private const val OWNER_PID_CONNECTIONS = 4
    private const val INSUFFICIENT_BUFFER = 122
    private const val ESTABLISHED = 5

    private data class Row(val pid: Long, val remote: InetAddress)

    fun current(): List<ProgramTraffic> = (table(AF_INET) + table(AF_INET6))
        .filterNot { it.remote.isLoopbackAddress || it.remote.isAnyLocalAddress }
        .groupBy { it.pid }
        .mapNotNull { (pid, rows) -> ProcessHandle.of(pid).flatMap { it.info().command() }.orElse(null)?.let { File(it) to rows } }
        .groupBy({ it.first.path.lowercase() }, { it })
        .map { (_, group) ->
            val rows = group.flatMap { it.second }
            ProgramTraffic(group.first().first, rows.size, rows.map { it.remote.hostAddress.substringBefore('%') }.distinct())
        }
        .sortedWith(compareByDescending<ProgramTraffic> { it.connections }.thenBy { it.program.name.lowercase() })

    private fun table(family: Int): List<Row> {
        val size = IntByReference(0)
        var status = api.GetExtendedTcpTable(null, size, false, family, OWNER_PID_CONNECTIONS, 0)
        var attempts = 0
        // A tabela pode crescer entre a consulta do tamanho e a leitura.
        while (status == INSUFFICIENT_BUFFER && attempts++ < 5) {
            size.value += 4096
            val memory = Memory(size.value.toLong())
            status = api.GetExtendedTcpTable(memory, size, false, family, OWNER_PID_CONNECTIONS, 0)
            if (status == 0) return parse(memory, family)
        }
        return emptyList()
    }

    private fun parse(m: Memory, family: Int): List<Row> = List(m.getInt(0)) { i ->
        if (family == AF_INET) {
            // estado, IP local, porta local, IP remoto, porta remota, PID
            val o = 4L + i * 24L
            Triple(m.getInt(o), m.getByteArray(o + 12, 4), m.getInt(o + 20))
        } else {
            // IP local (16), escopo, porta, IP remoto (16), escopo, porta, estado, PID
            val o = 4L + i * 56L
            Triple(m.getInt(o + 48), m.getByteArray(o + 24, 16), m.getInt(o + 52))
        }
    }.filter { it.first == ESTABLISHED }.map { Row(it.third.toLong() and 0xFFFFFFFFL, InetAddress.getByAddress(it.second)) }
}
