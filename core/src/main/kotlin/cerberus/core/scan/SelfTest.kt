package cerberus.core.scan

data class SelfTestResult(val layer: Layer, val passed: Boolean, val message: String)

/**
 * Prova que cada camada ativa detecta de verdade, com o arquivo EICAR só em memória
 * (gravá-lo no disco acionaria o antivírus do Windows).
 */
class SelfTest(private val engines: List<ScanEngine>) {
    fun run(): List<SelfTestResult> = engines.map { engine ->
        if (!engine.ready) return@map SelfTestResult(engine.layer, false, "Base não carregada")
        try {
            val hits = engine.scan(MemoryTarget("teste", TestFileEngine.sample()))
            when {
                hits.isNotEmpty() -> SelfTestResult(engine.layer, true, hits.first().name)
                else -> SelfTestResult(engine.layer, false, "Não reconheceu o arquivo de teste")
            }
        } catch (e: Exception) {
            SelfTestResult(engine.layer, false, e.message ?: "Falha ao analisar")
        }
    }
}
