package cerberus.core.scan

/**
 * Reconhece o arquivo EICAR, que é inofensivo e existe para testar antivírus.
 *
 * Regra oficial: os 68 caracteres vêm no início e o arquivo tem no máximo 128 bytes, sendo o
 * resto só espaços, tabulações, quebras de linha ou Ctrl+Z.
 */
class TestFileEngine : ScanEngine {
    override val layer = Layer.TEST_FILE
    override val ready = true

    override fun scan(target: ScanTarget): List<Detection> {
        if (target.size !in 68..128) return emptyList()
        val bytes = target.open().use { it.readBytes() }
        if (bytes.size !in 68..128) return emptyList()
        val sample = sample()
        val matches = sample.indices.all { bytes[it] == sample[it] } &&
            (sample.size until bytes.size).all { bytes[it].toInt() in PADDING }
        return if (matches) listOf(Detection(Layer.TEST_FILE, "EICAR-Test-File", Verdict.MALICIOUS, "Arquivo de teste inofensivo")) else emptyList()
    }

    companion object {
        private val PADDING = setOf(0x20, 0x09, 0x0A, 0x0D, 0x1A)

        /** Montado em partes para que o próprio código não seja apontado por outros antivírus. */
        fun sample(): ByteArray = listOf(
            "X5O!P%@AP[4\\PZX54(P^)7CC)7}", "\$EICAR-STANDARD-", "ANTIVIRUS-TEST-", "FILE!\$H+H*",
        ).joinToString("").toByteArray(Charsets.US_ASCII)
    }
}
