package cerberus.core.engine

import cerberus.core.scan.Detection
import cerberus.core.scan.Layer
import cerberus.core.scan.Verdict

/**
 * Apps de espionagem conhecidos, pelo certificado e pelo nome do pacote.
 *
 * Um campo por tabulação: `c` ou `p`, o SHA-1 do certificado ou o pacote, e o nome do app.
 */
class AppIndicators(text: String = "") {
    private val certificates = HashMap<String, String>()
    private val packages = HashMap<String, String>()

    init {
        for (line in text.lineSequence()) {
            val f = line.split('\t')
            if (f.size == 3) (if (f[0] == "c") certificates else packages)[f[1].lowercase()] = f[2]
        }
    }

    val size get() = certificates.size + packages.size

    /** O certificado prova a autoria; só o nome do pacote qualquer um pode copiar, então vale como suspeita. */
    fun find(packageName: String, certificateSha1: String): Detection? =
        certificates[certificateSha1.lowercase()]?.let {
            Detection(Layer.APP_RISK, "App espião: $it", Verdict.MALICIOUS, "Assinado por quem faz o $it, usado para vigiar alguém sem que a pessoa saiba")
        } ?: packages[packageName.lowercase()]?.let {
            Detection(Layer.APP_RISK, "Possível app espião: $it", Verdict.SUSPICIOUS, "Tem o mesmo nome de pacote do $it, usado para vigiar alguém sem que a pessoa saiba")
        }
}

/** Endereços IP denunciados: um por linha, com o motivo depois de uma tabulação. */
class NetworkIndicators(text: String = "") {
    private val addresses = text.lineSequence().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
    val size get() = addresses.size
    fun find(ip: String): String? = addresses[ip]
}
