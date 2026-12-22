package cerberus.core.scan

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class Threat(
    /** O que foi detectado (pode ser um item dentro de um zip). */
    val path: String,
    /** O arquivo do disco que contém a ameaça; é ele que vai para a quarentena. */
    val container: String?,
    val sha256: String,
    val size: Long,
    val detections: List<Detection>,
) {
    val verdict: Verdict get() = if (detections.any { it.verdict == Verdict.MALICIOUS }) Verdict.MALICIOUS else Verdict.SUSPICIOUS
    val name: String get() = (detections.firstOrNull { it.verdict == Verdict.MALICIOUS } ?: detections.first()).name

    /** Programa indesejado ou ferramenta de risco: incomoda ou serve a golpes, mas não é malware por si só. */
    val unwanted: Boolean get() = verdict == Verdict.SUSPICIOUS && detections.all { UNWANTED.containsMatchIn(it.name) }

    private companion object {
        val UNWANTED = Regex("(^|[_.])(PUA|PUP|HKTL|HACKTOOL|ADWARE|RISKWARE)([_.]|$)", RegexOption.IGNORE_CASE)
    }
}

/** Etapa de uma análise. As primeiras têm prioridade: o que já está em execução é visto antes das pastas. */
data class ScanStage(val label: String, val roots: List<File>)

data class Skipped(val path: String, val reason: String)

data class TargetResult(val threat: Threat?, val skipped: String?)

data class ScanProgress(
    val running: Boolean = true,
    /** Etapa em andamento, quando a análise tem mais de uma. */
    val stage: String? = null,
    val scanned: Long = 0,
    /** `null` enquanto a contagem inicial não termina. */
    val total: Long? = null,
    val bytes: Long = 0,
    val current: String = "",
    val threats: List<Threat> = emptyList(),
    val skippedCount: Long = 0,
    /** Amostra dos itens não analisados, para a tela de detalhes. */
    val skipped: List<Skipped> = emptyList(),
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val cancelled: Boolean = false,
) {
    val fraction: Float? get() = total?.takeIf { it > 0 }?.let { (scanned.toFloat() / it).coerceIn(0f, 1f) }
}

class Scanner(
    private val engines: List<ScanEngine>,
    private val expander: ArchiveExpander = ArchiveExpander(),
    /** Acima disso só a lista de hashes é consultada. */
    private val maxDeepScan: Long = 512L shl 20,
    private val workers: Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val activeLayers: List<Layer> get() = engines.filter { it.ready }.map { it.layer }

    /** Analisa um único alvo, incluindo o conteúdo de compactados. */
    fun scan(target: ScanTarget): TargetResult {
        val problems = LinkedHashSet<String>()
        runEngines(target, problems)?.let { return TargetResult(it.toThreat(target), null) }

        if (target.size <= maxDeepScan && ArchiveExpander.isZip(target)) {
            var found: Threat? = null
            val partial = expander.expand(target) { entry ->
                found = runEngines(entry, problems, insideArchive = true)?.toThreat(entry, target.file)
                found == null
            }
            found?.let { return TargetResult(it, null) }
            partial?.let(problems::add)
        }
        return TargetResult(null, problems.takeIf { it.isNotEmpty() }?.joinToString("; "))
    }

    private fun runEngines(target: ScanTarget, problems: MutableSet<String>, insideArchive: Boolean = false): List<Detection>? {
        val suspicious = mutableListOf<Detection>()
        for (engine in engines) {
            if (!engine.ready) continue
            // O ClamAV abre compactados sozinho; repetir por item só gastaria tempo.
            if (insideArchive && engine.layer == Layer.CLAMAV) continue
            if (target.size > maxDeepScan && engine.layer != Layer.HASH && engine.layer != Layer.TEST_FILE) {
                problems += "Grande demais para análise completa"
                continue
            }
            val hits = try {
                engine.scan(target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problems += "${engine.layer.label}: ${e.message ?: e.javaClass.simpleName}"
                continue
            }
            suspicious += hits
            if (hits.any { it.verdict == Verdict.MALICIOUS }) return suspicious
        }
        return suspicious.takeIf { it.isNotEmpty() }
    }

    private fun List<Detection>.toThreat(target: ScanTarget, container: File? = target.file) =
        Threat(target.path, container?.path, target.open().use { it.sha256() }.toHex(), target.size, this)

    /** Varre arquivos e pastas, publicando o andamento em [progress]. Cancelar a corrotina interrompe a varredura. */
    suspend fun scan(roots: List<File>, walker: FileWalker, progress: MutableStateFlow<ScanProgress>) =
        scanStages(listOf(ScanStage("", roots)), walker, progress)

    /** O mesmo, uma etapa depois da outra. */
    suspend fun scanStages(stages: List<ScanStage>, walker: FileWalker, progress: MutableStateFlow<ScanProgress>) {
        progress.value = ScanProgress()
        val completed = AtomicBoolean(false)
        try {
            coroutineScope {
                val counting = launch(dispatcher) {
                    var n = 0L
                    for (stage in stages) for (f in walker.walk(stage.roots)) {
                        n++
                        if (n % 256 == 0L) ensureActive()
                    }
                    progress.update { it.copy(total = n) }
                }
                val files = Channel<File>(256)
                launch(dispatcher) {
                    try {
                        for (stage in stages) {
                            progress.update { it.copy(stage = stage.label.ifEmpty { null }) }
                            for (f in walker.walk(stage.roots) { p, r -> progress.skip(p, r) }) files.send(f)
                        }
                    } finally {
                        files.close()
                    }
                }
                val jobs = List(workers) {
                    launch(dispatcher) {
                        for (f in files) {
                            ensureActive()
                            progress.update { it.copy(current = f.path) }
                            scanFile(f, progress)
                        }
                    }
                }
                jobs.forEach { it.join() }
                counting.join()
            }
            completed.set(true)
        } finally {
            progress.update {
                it.copy(
                    running = false,
                    stage = null,
                    finishedAt = System.currentTimeMillis(),
                    cancelled = !completed.get(),
                    // Arquivos criados ou apagados durante a varredura não deixam a barra incompleta.
                    total = if (completed.get()) it.scanned else it.total,
                )
            }
        }
    }

    private fun scanFile(file: File, progress: MutableStateFlow<ScanProgress>) {
        val target = FileTarget(file)
        val result = try {
            scan(target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.io.FileNotFoundException) {
            TargetResult(null, if (file.exists()) "Em uso ou sem permissão" else null)
        } catch (e: java.io.IOException) {
            TargetResult(null, "Em uso ou sem permissão")
        }
        progress.update { p ->
            p.copy(
                scanned = p.scanned + 1,
                bytes = p.bytes + target.size,
                threats = result.threat?.let { p.threats + it } ?: p.threats,
            )
        }
        result.skipped?.let { progress.skip(file.path, it) }
    }

    private fun MutableStateFlow<ScanProgress>.skip(path: String, reason: String) = update {
        it.copy(
            skippedCount = it.skippedCount + 1,
            skipped = if (it.skipped.size < MAX_SKIPPED_SAMPLE) it.skipped + Skipped(path, reason) else it.skipped,
        )
    }

    private companion object {
        const val MAX_SKIPPED_SAMPLE = 200
    }
}
