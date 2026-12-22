package cerberus.base

import cerberus.core.engine.ThreatBase
import cerberus.core.engine.YaraXEngine
import cerberus.core.scan.FileTarget
import cerberus.core.scan.HashDatabase
import cerberus.core.scan.TestFileEngine
import cerberus.core.scan.Verdict
import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import cerberus.core.update.SignedPackage
import java.io.File
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

private const val HELP = """Uso:
  inicial <pasta das fontes>            grava a base que vai dentro do app (sem assinatura)
  publicar <pasta das fontes> <saída>   grava o pacote assinado; a chave vem da variável CERBERUS_CHAVE_BASE
  chave <arquivo>                       cria uma chave nova, grava a privada no arquivo e mostra a pública"""

private const val BUNDLED = "core/src/main/resources/cerberus/base-inicial.zip"
private const val MIN_HASHES = 5_000
private const val MAX_MUTED = 25

fun main(args: Array<String>) {
    when (args.getOrNull(0)) {
        "inicial" -> build(File(args[1]), File(BUNDLED), null)
        "publicar" -> {
            val key = SignedPackage.parseKey(System.getenv("CERBERUS_CHAVE_BASE") ?: fail("Defina CERBERUS_CHAVE_BASE"))
            // Um pacote que o app recusaria não pode ser publicado.
            val public = SignedPackage.publicKeyOf(key)
            if (ThreatBase.embeddedKeys().none { it.contentEquals(public) }) fail("A chave pública correspondente não está em chaves-base.txt")
            build(File(args[1]), File(args[2]), key)
        }
        "chave" -> {
            val file = File(args[1])
            if (!file.createNewFile()) fail("$file já existe; não vou sobrescrever uma chave")
            val key = ByteArray(32).also(SecureRandom()::nextBytes)
            file.writeText(key.toHex())
            println(SignedPackage.publicKeyOf(key).toHex())
        }
        else -> fail(HELP)
    }
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}

/** [output] pode ser uma pasta: o nome do arquivo então leva a versão. */
private fun build(from: File, output: File, key: ByteArray?) {
    val sources = Sources(from)
    val work = File("build/base").apply { deleteRecursively(); mkdirs() }
    val rules = ThreatBase.readRules(sources.rules)
    val clean = cleanFiles()
    println("Arquivos limpos para o teste: ${clean.size}")

    val muted = mutedRules(rules, clean)
    println("Regras que acusaram arquivos limpos: ${muted.size} ${muted.keys}")
    if (muted.size > MAX_MUTED) fail("Regras demais acusaram arquivos limpos; confira antes de publicar")

    val known = clean.parallelStream().map { runCatching { it.inputStream().use { s -> s.sha256() }.toHex() }.getOrDefault("") }.toList().toSet()
    val hashes = sources.hashes().filterKeys { it !in known && it != EMPTY_FILE } +
        // Com o arquivo de teste na lista, o autoteste do app prova que esta camada detecta.
        (TestFileEngine.sample().inputStream().sha256().toHex() to "EICAR-Test-File")
    if (hashes.size < MIN_HASHES) fail("Só ${hashes.size} hashes: alguma fonte veio incompleta")

    fun file(name: String) = File(work, name)
    HashDatabase.write(file(ThreatBase.HASHES), hashes)
    val apps = sources.apps().also { file(ThreatBase.APPS).writeText(it.joinToString("\n")) }
    val network = sources.network().also { file(ThreatBase.NETWORK).writeText(it.joinToString("\n")) }
    if (apps.size < 200 || network.isEmpty()) fail("Fonte incompleta: ${apps.size} apps, ${network.size} endereços")
    file(ThreatBase.RULES).writeBytes(rules)
    file(ThreatBase.MUTED).writeText(muted.keys.joinToString("\n"))

    val now = LocalDateTime.now(ZoneOffset.UTC)
    val version = now.format(DateTimeFormatter.ofPattern("yyyyMMddHH")).toLong()
    val target = if (output.extension == "zip") output else File(output, "cerberus-base-$version.zip")
    target.absoluteFile.parentFile.mkdirs()
    SignedPackage.create(target, version, now.toEpochSecond(ZoneOffset.UTC), work.listFiles()!!.sorted(), key)
    println("Base $version: ${hashes.size} hashes, ${apps.size} indicadores de apps, ${network.size} endereços, ${target.length() / 1024} KB em $target")
}

private const val EMPTY_FILE = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

/** Programas do Windows e os instalados: numa máquina limpa, qualquer acusação aqui é engano. */
private fun cleanFiles(): List<File> {
    val windows = File(System.getenv("SystemRoot") ?: fail("O teste de falsos positivos precisa do Windows"))
    val programs = System.getenv("ProgramFiles")?.let(::File)
    fun File.programs(depth: Int, max: Int) = walkTopDown().maxDepth(depth).onFail { _, _ -> }
        .filter { it.extension.lowercase() in setOf("exe", "dll", "sys", "ps1", "msi", "jar") && it.isFile && it.length() < 64L shl 20 }.take(max).toList()
    return windows.programs(1, 200) + File(windows, "System32").programs(1, 6000) + programs?.programs(5, 6000).orEmpty()
}

private fun mutedRules(source: ByteArray, clean: List<File>): Map<String, String> {
    val muted = ConcurrentHashMap<String, String>()
    val unread = AtomicInteger()
    YaraXEngine(File(System.getProperty("cerberus.nativos"), "yara_x_capi.dll").absolutePath).use { engine ->
        val rules = engine.compile(source)
        println("Regras: ${rules.count}")
        if (rules.count < ThreatBase.MIN_RULES) fail("Pacote de regras incompleto")
        engine.use(rules)
        clean.parallelStream().forEach { f ->
            runCatching { engine.scan(FileTarget(f)) }.onFailure { unread.incrementAndGet() }.getOrNull()
                ?.filter { it.verdict == Verdict.MALICIOUS }?.forEach { muted.putIfAbsent(it.name, f.path) }
        }
    }
    if (unread.get() > clean.size / 10) fail("${unread.get()} arquivos limpos não puderam ser lidos")
    muted.forEach { (rule, file) -> println("  $rule acusou $file") }
    return muted.toSortedMap()
}
