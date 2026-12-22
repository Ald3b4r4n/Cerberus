package cerberus.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class ThemeChoice(val label: String) { SYSTEM("Seguir o Windows"), DARK("Escuro"), LIGHT("Claro") }

@Serializable
enum class ScanSchedule(val label: String, val days: Int) { NEVER("Nunca", 0), DAILY("Todo dia", 1), WEEKLY("Toda semana", 7) }

@Serializable
enum class ActivityKind { SCAN, THREAT, QUARANTINE, RESTORE, UPDATE, ALERT, FIREWALL, STARTUP }

@Serializable
data class Activity(val at: Long, val kind: ActivityKind, val text: String, val detail: String? = null)

@Serializable
data class LastScan(val at: Long, val files: Long, val threats: Int, val skipped: Long, val duration: Long)

@Serializable
data class Settings(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val watchEnabled: Boolean = true,
    /** `null` = pastas padrão (Downloads e Área de Trabalho). */
    val watchFolders: List<String>? = null,
    val autoQuarantine: Boolean = true,
    val useClamAv: Boolean = false,
    val closeToTray: Boolean = true,
    /** Arquivos em que o usuário decidiu confiar: SHA-256 e nome. */
    val trusted: Map<String, String> = emptyMap(),
    /** Pastas que as análises e a vigilância pulam. */
    val excludedFolders: List<String> = emptyList(),
    /** Avisar também sobre programas indesejados e ferramentas de risco. */
    val warnUnwanted: Boolean = true,
    /** Arquivos-isca nas pastas vigiadas. Desligado de fábrica: grava nas pastas do usuário. */
    val decoys: Boolean = false,
    val schedule: ScanSchedule = ScanSchedule.NEVER,
    val lastScheduledScan: Long = 0,
    /** Itens de inicialização que o usuário reconheceu e não quer mais ver como aviso. */
    val knownStartup: Set<String> = emptySet(),
    val lastScan: LastScan? = null,
    val lastUpdateCheck: Long = 0,
    /** Procurar versão nova do Cerberus no GitHub ao abrir. */
    val checkForUpdates: Boolean = true,
    val activity: List<Activity> = emptyList(),
) {
    /** Conta da última análise de qualquer tipo; uma agendada que o usuário parou só volta no próximo prazo. */
    fun scanIsDue(now: Long): Boolean =
        schedule != ScanSchedule.NEVER && now - maxOf(lastScan?.at ?: 0, lastScheduledScan) >= schedule.days * 86_400_000L
}

class SettingsFile(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true; coerceInputValues = true }

    fun load(): Settings = runCatching { json.decodeFromString(Settings.serializer(), file.readText()) }.getOrDefault(Settings())

    @Synchronized
    fun save(settings: Settings) {
        file.parentFile.mkdirs()
        val temp = File(file.parentFile, file.name + ".novo")
        temp.writeText(json.encodeToString(Settings.serializer(), settings))
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
