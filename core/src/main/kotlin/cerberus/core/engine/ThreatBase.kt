package cerberus.core.engine

import cerberus.core.scan.FileTarget
import cerberus.core.scan.HashDatabase
import cerberus.core.scan.HashEngine
import cerberus.core.scan.Verdict
import cerberus.core.update.BaseStore
import cerberus.core.update.GITHUB_REPO
import cerberus.core.update.InstalledBase
import cerberus.core.update.ReleaseClient
import cerberus.core.update.SignedPackage
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * A base de detecção do PC e do Android: hashes, regras YARA, apps espiões e endereços denunciados.
 *
 * O app já vem com uma base. Com a chave pública no app, as novas chegam em um pacote assinado
 * publicado pelo projeto. Sem ela, só as regras se renovam, direto do YARA Forge.
 */
class ThreatBase(
    dir: File,
    private val temp: File,
    private val yara: YaraXEngine?,
    val hashes: HashEngine,
    userAgent: String,
    api: String = GITHUB,
    private val trustedKeys: List<ByteArray> = embeddedKeys(),
    private val bundled: () -> java.io.InputStream? = { ThreatBase::class.java.getResourceAsStream("/cerberus/base-inicial.zip") },
    private val cleanSamples: () -> List<File> = ::emptyList,
) {
    data class Info(
        val version: String? = null,
        val installedAt: Long? = null,
        val rules: Int = 0,
        val hashes: Int = 0,
        val apps: Int = 0,
        val addresses: Int = 0,
        val canRollBack: Boolean = false,
    )

    sealed interface Result {
        data object AlreadyLatest : Result
        data class Updated(val info: Info) : Result
    }

    private val store = BaseStore(dir)
    private val own = ReleaseClient(GITHUB_REPO, userAgent, api)
    private val forge = ReleaseClient("YARAHQ/yara-forge", userAgent)

    @Volatile var apps = AppIndicators()
        private set
    @Volatile var network = NetworkIndicators()
        private set

    /** Verdadeiro quando as bases novas chegam assinadas pelo projeto. */
    val signed: Boolean get() = trustedKeys.isNotEmpty()

    fun info(): Info = store.installed().let {
        Info(it?.version, it?.installedAt, yara?.ruleCount ?: 0, hashes.database?.size ?: 0, apps.size, network.size, store.canRollBack())
    }

    /** Põe em uso a base instalada; na primeira vez, ou se o app trouxe uma mais nova, a que veio com ele. */
    @Synchronized
    fun load() {
        installBundled()
        activate()
    }

    private fun installBundled() {
        val pkg = File(temp, "base-inicial.zip")
        try {
            (bundled() ?: return).use { i -> pkg.outputStream().use { i.copyTo(it) } }
            val version = SignedPackage.peekBundled(pkg).version
            if (version <= ownVersion()) return
            install("$version", "Veio com o app") { SignedPackage.extract(pkg, it, null, 0) }
        } finally {
            pkg.delete()
        }
    }

    private fun ownVersion(): Long = store.installed()?.version?.substringBefore('+')?.toLongOrNull() ?: 0

    private fun activate() {
        hashes.database = store.file(HASHES)?.let(HashDatabase::open)
        apps = AppIndicators(store.file(APPS)?.readText().orEmpty())
        network = NetworkIndicators(store.file(NETWORK)?.readText().orEmpty())
        val engine = yara ?: return
        val source = store.file(RULES) ?: return engine.use(null)
        val rules = try {
            engine.deserialize(store.file(COMPILED)?.readBytes() ?: throw IOException("Sem regras compiladas"))
        } catch (e: IOException) {
            // O formato compilado muda com a versão do motor: o texto sempre serve.
            engine.compile(source.readBytes())
        }
        engine.use(rules, store.file(MUTED)?.readLines().orEmpty().toSet())
    }

    /** Só troca a base em uso depois que tudo na nova abriu e nenhum arquivo limpo foi acusado. */
    private fun install(version: String, source: String, fill: (File) -> Unit) = store.install(InstalledBase(version, System.currentTimeMillis(), source)) { dir ->
        fill(dir)
        val known = HashEngine(HashDatabase.open(File(dir, HASHES)))
        val clean = cleanSamples().map(::FileTarget)
        fun refuse(name: String, file: FileTarget): Nothing = throw IOException("Base recusada: $name acusou ${file.file.name}, que é do sistema")
        for (f in clean) known.scan(f).firstOrNull()?.let { refuse(it.name, f) }

        val engine = yara ?: return@install
        engine.compile(File(dir, RULES).readBytes()).use { rules ->
            if (rules.count < MIN_RULES) throw IOException("Base incompleta: só ${rules.count} regras")
            val muted = File(dir, MUTED).takeIf { it.isFile }?.readLines().orEmpty()
            for (f in clean) engine.scanWith(rules, f).firstOrNull { it.verdict == Verdict.MALICIOUS && it.name !in muted }?.let { refuse(it.name, f) }
            File(dir, COMPILED).writeBytes(rules.serialize())
        }
    }

    @Synchronized
    fun update(isCancelled: () -> Boolean = { false }, onStage: (String, Float?) -> Unit = { _, _ -> }): Result {
        onStage("Procurando uma base nova", null)
        return if (signed) updateSigned(isCancelled, onStage) else updateRules(isCancelled, onStage)
    }

    private fun updateSigned(isCancelled: () -> Boolean, onStage: (String, Float?) -> Unit): Result {
        val release = own.fetch("tags/$TAG") ?: throw IOException("A base ainda não foi publicada")
        val (asset, version) = release.assets.mapNotNull { a -> PACKAGE.matchEntire(a.name)?.let { a to it.groupValues[1].toLong() } }.maxByOrNull { it.second }
            ?: throw IOException("A base ainda não foi publicada")
        if (version <= ownVersion()) return Result.AlreadyLatest
        val pkg = File(temp, "base.zip")
        try {
            own.download(release.assets, asset, pkg, isCancelled) { onStage("Baixando a base", it) }
            onStage("Conferindo e testando a base", null)
            install("$version", "Cerberus") { dir ->
                val got = SignedPackage.extract(pkg, dir, trustedKeys, ownVersion())
                if (got.version != version) throw IOException("A base recebida não é a anunciada")
            }
        } finally {
            pkg.delete()
        }
        activate()
        return Result.Updated(info())
    }

    private fun updateRules(isCancelled: () -> Boolean, onStage: (String, Float?) -> Unit): Result {
        val release = forge.fetch("latest") ?: throw IOException("As regras não foram encontradas")
        val installed = store.installed() ?: throw IOException("A base inicial não foi carregada")
        if (release.tag == installed.version.substringAfter('+', "")) return Result.AlreadyLatest
        val asset = release.assets.firstOrNull { it.name == FORGE_PACKAGE } ?: throw IOException("O pacote de regras não foi encontrado")
        val zip = File(temp, FORGE_PACKAGE)
        try {
            forge.download(release.assets, asset, zip, isCancelled) { onStage("Baixando regras", it) }
            onStage("Compilando e testando regras", null)
            install("${ownVersion()}+${release.tag}", "YARA Forge") { dir ->
                for (name in listOf(HASHES, APPS, NETWORK, MUTED)) store.file(name)?.copyTo(File(dir, name))
                File(dir, RULES).writeBytes(readRules(zip))
            }
        } finally {
            zip.delete()
        }
        activate()
        return Result.Updated(info())
    }

    @Synchronized
    fun rollBack() {
        store.rollBack()
        activate()
    }

    companion object {
        const val HASHES = "hashes.cbh"
        const val APPS = "apps.txt"
        const val NETWORK = "rede.txt"
        const val RULES = "regras.yar"
        const val MUTED = "ignoradas.txt"
        const val TAG = "base"
        const val MIN_RULES = 1000
        private const val COMPILED = "regras.yrc"
        private const val GITHUB = "https://api.github.com"
        private const val FORGE_PACKAGE = "yara-forge-rules-core.zip"
        private const val FORGE_ENTRY = "packages/core/yara-rules-core.yar"
        private const val MAX_RULES = 128L shl 20
        private val PACKAGE = Regex("cerberus-base-(\\d{10})\\.zip")

        /** Chaves públicas Ed25519, uma por linha em hexadecimal. Aceitar mais de uma permite trocar de chave. */
        fun embeddedKeys(): List<ByteArray> = ThreatBase::class.java.getResourceAsStream("/cerberus/chaves-base.txt")
            ?.bufferedReader()?.use { r -> r.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.map(SignedPackage::parseKey) }.orEmpty()

        /** O YARA Forge não cobre o arquivo EICAR; sem esta regra o autoteste não provaria nada nesta camada. */
        private val SELF_TEST_RULE = """
            rule Cerberus_Teste_EICAR {
                meta:
                    description = "Arquivo de teste inofensivo"
                    score = 100
                strings:
                    ${'$'}a = "ANTIVIRUS-TEST-FILE!${'$'}H+H*"
                condition:
                    filesize <= 128 and ${'$'}a at 43
            }
        """.trimIndent()

        /** Regras do pacote oficial do YARA Forge, mais a do arquivo de teste. */
        fun readRules(zip: File): ByteArray = ZipFile(zip).use { z ->
            val entry = z.getEntry(FORGE_ENTRY) ?: throw IOException("Pacote de regras em formato desconhecido")
            if (entry.size !in 1..MAX_RULES) throw IOException("Pacote de regras grande demais")
            z.getInputStream(entry).use { it.readBytes() } + "\n$SELF_TEST_RULE\n".toByteArray()
        }
    }
}
