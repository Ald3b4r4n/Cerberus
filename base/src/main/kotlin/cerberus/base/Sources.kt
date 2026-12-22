package cerberus.base

import java.io.File

/** Lê as fontes já baixadas por `base/baixar-fontes.sh`. Só entram fontes cuja licença permite redistribuir. */
class Sources(private val dir: File) {
    private val hex64 = Regex("[0-9a-fA-F]{64}")

    /** SHA-256 e nome da ameaça. Quando duas fontes citam o mesmo arquivo, vale o nome da primeira. */
    fun hashes(): Map<String, String> = LinkedHashMap<String, String>().apply {
        fun put(hash: String, name: String) { if (hex64.matches(hash)) putIfAbsent(hash.lowercase(), name.take(120)) }

        lines("stalkerware/samples.csv").drop(1).map { it.split(',') }.filter { it.size >= 5 }.forEach { put(it[0], "App espião: ${it.last().trim()}") }

        val eset = File(dir, "eset")
        eset.walk().filter { it.name == "samples.sha256" }.sorted().forEach { f ->
            val family = f.parentFile.relativeTo(eset).path.replace('\\', '/').replace('_', ' ')
            f.forEachLine { l -> hex64.find(l)?.let { put(it.value, "ESET: $family") } }
        }

        lines("signature-base/iocs/hash-iocs.txt").filterNot { it.startsWith("#") }.forEach { l ->
            put(l.substringBefore(';').trim(), "signature-base: ${l.substringAfter(';').substringBefore(" http").trim().ifEmpty { "amostra conhecida" }}")
        }
    }

    /** Formato de [cerberus.core.engine.AppIndicators]. */
    fun apps(): List<String> {
        val out = LinkedHashSet<String>()
        var name = ""
        var section = ""
        for (line in lines("stalkerware/ioc.yaml")) {
            when {
                line.startsWith("- name:") -> { name = line.substringAfter(':').trim(); section = "" }
                line.startsWith("  - ") -> {
                    val value = line.removePrefix("  - ").trim()
                    if (section == "packages" && PACKAGE.matches(value)) out += "p\t$value\t$name"
                    if (section == "certificates" && SHA1.matches(value) && value.uppercase() !in PUBLIC_KEYS) out += "c\t${value.lowercase()}\t$name"
                }
                line.startsWith("  ") && line[2] != ' ' -> section = line.trim().removeSuffix(":")
            }
        }
        return out.toList()
    }

    /** Formato de [cerberus.core.engine.NetworkIndicators]. */
    fun network(): List<String> {
        val out = LinkedHashMap<String, String>()
        lines("feodo.csv").filterNot { it.startsWith("#") }.map { l -> l.split(',').map { it.trim('"') } }
            .filter { it.size >= 6 && IP.matches(it[1]) }.forEach { out[it[1]] = "Controla computadores infectados (${it[5]}), segundo o Feodo Tracker" }
        lines("ipsum6.txt").map { it.trim() }.filter(IP::matches).forEach { out.putIfAbsent(it, "Aparece em 6 ou mais listas públicas de ataques") }
        return out.map { "${it.key}\t${it.value}" }
    }

    val rules get() = File(dir, "yara-forge-rules-core.zip")

    private fun lines(name: String) = File(dir, name).also { require(it.isFile) { "Fonte ausente: $it" } }.readLines()

    private companion object {
        val IP = Regex("""(\d{1,3}\.){3}\d{1,3}""")
        val SHA1 = Regex("[0-9a-fA-F]{40}")
        val PACKAGE = Regex("""[A-Za-z]\w*(\.\w+)+""")

        /** Chaves de teste publicadas com o código do Android: muitos apps e aparelhos legítimos usam. */
        val PUBLIC_KEYS = setOf(
            "61ED377E85D386A8DFEE6B864BD85B0BFAA5AF81",
            "27196E386B875E76ADF700E7EA84E4C6EEE33DFA",
            "5B368CFF2DA2686996BC95EAC190EAA4F5630FE5",
            "B79DF4A82E90B57EA76525AB7037AB238A42F5D3",
        )
    }
}
