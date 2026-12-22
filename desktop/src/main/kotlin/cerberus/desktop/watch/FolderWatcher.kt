package cerberus.desktop.watch

import cerberus.core.behavior.BurstAlert
import cerberus.core.behavior.BurstDetector
import cerberus.core.behavior.Decoys
import com.sun.nio.file.ExtendedWatchEventModifier
import java.io.File
import java.io.IOException
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.StandardWatchEventKinds.OVERFLOW
import java.nio.file.WatchEvent
import java.nio.file.WatchKey
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Vigia pastas e entrega cada arquivo novo assim que ele termina de ser gravado.
 *
 * Detecta depois da gravação: não impede que o arquivo seja aberto antes da análise.
 */
class FolderWatcher(
    private val folders: List<File>,
    private val excluded: List<File>,
    private val onFile: (File) -> Unit,
    private val onBurst: (BurstAlert) -> Unit,
    private val settleMillis: Long = 1500,
    /** Iscas já plantadas nas pastas vigiadas. */
    private val decoys: Decoys? = null,
    private val onDecoy: (File) -> Unit = {},
) : AutoCloseable {
    private data class Pending(var size: Long, var stableSince: Long, val firstSeen: Long)

    private val service = FileSystems.getDefault().newWatchService()
    private val pending = HashMap<Path, Pending>()
    private val burst = BurstDetector()
    private val touched = HashSet<Path>()
    private val roots = HashMap<WatchKey, Path>()
    private val blocked = excluded.map { it.absoluteFile.toPath().normalize() }
    private val worker: Thread

    /** Pastas que estão mesmo sendo vigiadas. */
    val active: List<File>

    init {
        active = folders.filter { it.isDirectory }.filter { folder ->
            try {
                val path = folder.absoluteFile.toPath()
                roots[path.register(service, arrayOf<WatchEvent.Kind<*>>(ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE), ExtendedWatchEventModifier.FILE_TREE)] = path
                true
            } catch (e: IOException) {
                false
            }
        }
        worker = thread(name = "cerberus-vigia", isDaemon = true) { loop() }
    }

    private fun loop() {
        try {
            while (true) {
                val key = service.poll(400, TimeUnit.MILLISECONDS)
                if (key != null) {
                    val root = roots.getValue(key)
                    for (event in key.pollEvents()) {
                        if (event.kind() == OVERFLOW) recover(root) else changed(root.resolve(event.context() as Path), event.kind() == ENTRY_MODIFY)
                    }
                    key.reset()
                }
                deliver()
            }
        } catch (e: ClosedWatchServiceException) {
            // fechado de propósito
        } catch (e: InterruptedException) {
            // idem
        }
    }

    private fun changed(path: Path, modified: Boolean) {
        if (blocked.any(path::startsWith)) return
        val file = path.toFile()
        if (decoys != null && path in decoys) {
            // Alterada, renomeada ou apagada: uma isca só avisa uma vez.
            if (!decoys.intact(file) && touched.add(path)) onDecoy(file)
            return
        }
        if (!file.isFile) return
        val now = System.currentTimeMillis()
        if (modified) sample(file)?.let { head -> burst.onModified(file.path, BurstDetector.looksEncrypted(file.name, head), now)?.let(onBurst) }
        // Download em andamento: o navegador renomeia ao terminar, e o nome final gera outro evento.
        if (file.extension.lowercase() in PARTIAL) return
        val p = pending.getOrPut(path) { Pending(-1, now, now) }
        p.size = -1
    }

    private fun sample(file: File): ByteArray? = try {
        file.inputStream().use { it.readNBytes(8192) }
    } catch (e: IOException) {
        null
    }

    private fun deliver() {
        if (pending.isEmpty()) return
        val now = System.currentTimeMillis()
        val done = pending.entries.filter { (path, p) ->
            val size = path.toFile().length()
            if (size != p.size) {
                p.size = size
                p.stableSince = now
                false
            } else now - p.stableSince >= settleMillis && (canRead(path) || now - p.firstSeen > GIVE_UP)
        }.map { it.key }
        for (path in done) {
            pending.remove(path)
            val file = path.toFile()
            if (file.isFile && file.length() > 0) onFile(file)
        }
    }

    private fun canRead(path: Path) = try {
        path.toFile().inputStream().use { it.read() }
        true
    } catch (e: IOException) {
        !path.toFile().exists()
    }

    /** O Windows descartou eventos por excesso: revê o que mudou no último minuto. */
    private fun recover(root: Path) {
        val recent = System.currentTimeMillis() - 60_000
        root.toFile().walkTopDown().maxDepth(6).onEnter { d -> blocked.none(d.toPath()::startsWith) }
            .filter { it.isFile && it.lastModified() >= recent }.take(5000).forEach { changed(it.toPath(), false) }
    }

    override fun close() {
        service.close()
        worker.interrupt()
    }

    private companion object {
        val PARTIAL = setOf("crdownload", "part", "partial", "tmp", "download", "opdownload")
        const val GIVE_UP = 10 * 60_000L
    }
}
