package cerberus.core.engine

import cerberus.core.scan.Detection
import cerberus.core.scan.Layer
import cerberus.core.scan.MemoryTarget
import cerberus.core.scan.ScanEngine
import cerberus.core.scan.ScanTarget
import cerberus.core.scan.Verdict
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** API em C do YARA-X (yara_x.h, versão 1.25). Só 64 bits: `size_t` vira [Long]. */
@Suppress("FunctionName")
private interface YaraXApi : Library {
    fun yrx_last_error(): String?
    fun yrx_compiler_create(flags: Int, compiler: PointerByReference): Int
    fun yrx_compiler_destroy(compiler: Pointer)
    fun yrx_compiler_add_source(compiler: Pointer, source: ByteArray): Int
    fun yrx_compiler_build(compiler: Pointer): Pointer?
    fun yrx_rules_count(rules: Pointer): Int
    fun yrx_rules_serialize(rules: Pointer, buffer: PointerByReference): Int
    fun yrx_rules_deserialize(data: ByteArray, length: Long, rules: PointerByReference): Int
    fun yrx_rules_destroy(rules: Pointer)
    fun yrx_buffer_destroy(buffer: Pointer)
    fun yrx_scanner_create(rules: Pointer, scanner: PointerByReference): Int
    fun yrx_scanner_destroy(scanner: Pointer)
    fun yrx_scanner_set_timeout(scanner: Pointer, seconds: Long): Int
    fun yrx_scanner_fast_scan(scanner: Pointer, yes: Boolean): Int
    fun yrx_scanner_on_matching_rule(scanner: Pointer, callback: RuleCallback, userData: Pointer?): Int
    fun yrx_scanner_scan(scanner: Pointer, data: ByteArray, length: Long): Int
    fun yrx_scanner_scan_file(scanner: Pointer, path: ByteArray): Int
    fun yrx_rule_identifier(rule: Pointer, identifier: PointerByReference, length: LongByReference): Int
    fun yrx_rule_iter_metadata(rule: Pointer, callback: MetadataCallback, userData: Pointer?): Int

    interface RuleCallback : Callback {
        fun invoke(rule: Pointer, userData: Pointer?)
    }

    interface MetadataCallback : Callback {
        fun invoke(metadata: Pointer, userData: Pointer?)
    }
}

class YaraXException(message: String) : IOException(message)

/** Regras compiladas. Quem cria é responsável por chamar [close]. */
class YaraRules internal constructor(private val api: Any, internal val pointer: Pointer) : AutoCloseable {
    val count: Int get() = (api as YaraXApi).yrx_rules_count(pointer)

    fun serialize(): ByteArray {
        val lib = api as YaraXApi
        val out = PointerByReference()
        if (lib.yrx_rules_serialize(pointer, out) != 0) throw YaraXException("Não consegui salvar as regras compiladas")
        val buffer = out.value
        try {
            return buffer.getPointer(0).getByteArray(0, Math.toIntExact(buffer.getLong(8)))
        } finally {
            lib.yrx_buffer_destroy(buffer)
        }
    }

    override fun close() = (api as YaraXApi).yrx_rules_destroy(pointer)
}

/** [library] é o caminho da DLL no Windows ou o nome da biblioteca que vem no APK. */
class YaraXEngine(library: String) : ScanEngine, AutoCloseable {
    private val api: YaraXApi = LOADED.computeIfAbsent(library) { Native.load(it, YaraXApi::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")) }

    // Varreduras seguram a leitura; trocar as regras espera todas terminarem.
    private val lock = ReentrantReadWriteLock()
    private var rules: YaraRules? = null
    @Volatile private var muted: Set<String> = emptySet()
    private val idle = ConcurrentLinkedQueue<Session>()

    override val layer = Layer.YARA
    override val ready: Boolean get() = lock.read { rules != null }
    val ruleCount: Int get() = lock.read { rules?.count ?: 0 }

    /** Compila o texto das regras. Regras inválidas são ignoradas pelo YARA-X, sem derrubar as demais. */
    fun compile(source: ByteArray): YaraRules {
        val out = PointerByReference()
        check(api.yrx_compiler_create(RELAXED_REGEX, out) == 0) { "YARA-X não iniciou" }
        val compiler = out.value
        try {
            val status = api.yrx_compiler_add_source(compiler, source + 0)
            val error = if (status != 0) api.yrx_last_error() else null
            val built = api.yrx_compiler_build(compiler) ?: throw YaraXException(error ?: "Regras inválidas")
            val compiled = YaraRules(api, built)
            if (compiled.count == 0) {
                compiled.close()
                throw YaraXException(error?.lineSequence()?.first() ?: "Nenhuma regra válida")
            }
            return compiled
        } finally {
            api.yrx_compiler_destroy(compiler)
        }
    }

    fun deserialize(data: ByteArray): YaraRules {
        val out = PointerByReference()
        if (api.yrx_rules_deserialize(data, data.size.toLong(), out) != 0) throw YaraXException(api.yrx_last_error() ?: "Base incompatível")
        return YaraRules(api, out.value)
    }

    /** Passa a usar [newRules] e libera as anteriores. As regras em [ignored] acusaram arquivos limpos e não contam. */
    fun use(newRules: YaraRules?, ignored: Set<String> = emptySet()) = lock.write {
        while (true) idle.poll()?.close() ?: break
        rules?.close()
        rules = newRules
        muted = ignored
    }

    override fun scan(target: ScanTarget): List<Detection> = lock.read {
        val current = rules ?: return emptyList()
        val session = idle.poll() ?: Session(current)
        try {
            session.scan(target).filterNot { it.name in muted }
        } finally {
            idle.add(session)
        }
    }

    /** Analisa com regras ainda não ativadas, para testá-las antes da troca. */
    fun scanWith(candidate: YaraRules, target: ScanTarget): List<Detection> = Session(candidate).use { it.scan(target) }

    override fun close() = use(null)

    private inner class Session(rules: YaraRules) : AutoCloseable {
        private val hits = mutableListOf<Detection>()
        private var callbackError: Throwable? = null

        // A referência precisa viver tanto quanto o scanner: o código nativo guarda o ponteiro.
        private val onRule = object : YaraXApi.RuleCallback {
            override fun invoke(rule: Pointer, userData: Pointer?) {
                try {
                    hits += describe(rule)
                } catch (e: Throwable) {
                    callbackError = e
                }
            }
        }
        private val scanner: Pointer

        init {
            val out = PointerByReference()
            check(api.yrx_scanner_create(rules.pointer, out) == 0) { "YARA-X não iniciou o analisador" }
            scanner = out.value
            api.yrx_scanner_set_timeout(scanner, TIMEOUT_SECONDS)
            api.yrx_scanner_fast_scan(scanner, true)
            api.yrx_scanner_on_matching_rule(scanner, onRule, null)
        }

        fun scan(target: ScanTarget): List<Detection> {
            hits.clear()
            callbackError = null
            val file = target.file
            val status = when {
                target is MemoryTarget -> api.yrx_scanner_scan(scanner, target.bytes, target.size)
                file != null -> api.yrx_scanner_scan_file(scanner, file.absolutePath.toByteArray() + 0)
                else -> target.open().use { it.readBytes() }.let { api.yrx_scanner_scan(scanner, it, it.size.toLong()) }
            }
            callbackError?.let { throw YaraXException("Falha ao ler o resultado: ${it.message}") }
            when (status) {
                0 -> Unit
                SCAN_TIMEOUT -> if (hits.isEmpty()) throw YaraXException("Tempo esgotado")
                else -> throw YaraXException("Em uso ou sem permissão")
            }
            // O resultado mais grave primeiro: é o nome dele que aparece na tela.
            return hits.sortedBy { it.verdict != Verdict.MALICIOUS }
        }

        override fun close() = api.yrx_scanner_destroy(scanner)
    }

    private fun describe(rule: Pointer): Detection {
        val ptr = PointerByReference()
        val len = LongByReference()
        api.yrx_rule_identifier(rule, ptr, len)
        val id = ptr.value.getByteArray(0, len.value.toInt()).decodeToString()
        var score = DEFAULT_SCORE
        var description: String? = null
        val onMeta = object : YaraXApi.MetadataCallback {
            override fun invoke(metadata: Pointer, userData: Pointer?) {
                val type = metadata.getInt(8)
                when (metadata.getPointer(0).getString(0, "UTF-8")) {
                    "score" -> if (type == META_INT) score = metadata.getLong(16)
                    "description" -> if (type == META_STRING) description = metadata.getPointer(16).getString(0, "UTF-8")
                }
            }
        }
        api.yrx_rule_iter_metadata(rule, onMeta, null)
        return Detection(Layer.YARA, id, verdictOf(id, score), description)
    }

    companion object {
        // Fica carregada até o processo terminar: o YARA-X registra um tratador de exceções global, e
        // descarregar a biblioteca deixaria o Windows chamando um endereço que não existe mais.
        private val LOADED = ConcurrentHashMap<String, YaraXApi>()

        private const val RELAXED_REGEX = 2
        private const val SCAN_TIMEOUT = 4
        private const val TIMEOUT_SECONDS = 60L
        private const val META_INT = 0
        private const val META_STRING = 3
        private const val DEFAULT_SCORE = 50L

        /** Prefixos de regras que apontam indícios, ferramentas legítimas de administração ou drivers vulneráveis. */
        private val HINT_ONLY = Regex("(^|_)(SUSP|PUA|HKTL|HACKTOOL|INDICATOR|VULN|VULNERABLE|EXPL|WEBSHELL_GENERIC|LOLDRIVERS)(_|$)", RegexOption.IGNORE_CASE)

        /** Só pontuação alta em regra de família vira "malicioso"; o resto é "suspeito" e o usuário decide. */
        fun verdictOf(ruleId: String, score: Long): Verdict =
            if (score >= 75 && !HINT_ONLY.containsMatchIn(ruleId)) Verdict.MALICIOUS else Verdict.SUSPICIOUS
    }
}
