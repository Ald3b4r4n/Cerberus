package cerberus.android

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import cerberus.android.apps.AppInspector
import cerberus.android.apps.InspectedApp
import cerberus.android.files.FileCheck
import cerberus.android.files.FileChecker
import cerberus.android.guard.GuardService
import cerberus.android.net.FirewallService
import cerberus.android.update.AndroidUpdates
import cerberus.core.apps.RiskLevel
import cerberus.core.engine.ThreatBase
import cerberus.core.engine.YaraXEngine
import cerberus.core.scan.ArchiveExpander
import cerberus.core.scan.ArchiveLimits
import cerberus.core.scan.HashEngine
import cerberus.core.scan.Scanner
import cerberus.core.scan.SelfTest
import cerberus.core.scan.TestFileEngine
import cerberus.core.scan.Threat
import cerberus.core.scan.Verdict
import cerberus.core.update.GITHUB_REPO
import cerberus.core.update.ReleaseClient
import cerberus.core.update.Updater
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppsState(
    val apps: List<InspectedApp> = emptyList(),
    val threats: Map<String, Threat> = emptyMap(),
    val analyzedAt: Long? = null,
    /** Etapa em andamento: quantos de quantos. */
    val progress: Pair<Int, Int>? = null,
)

data class BaseState(
    val info: ThreatBase.Info = ThreatBase.Info(),
    /** O que está sendo feito com a base agora; `null` quando está parada. */
    val stage: String? = null,
    val error: String? = null,
    val yara: Boolean = true,
)

class CerberusApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val inspector by lazy { AppInspector(this) }
    // Num aparelho sem a biblioteca nativa (32 bits) as outras camadas continuam valendo, e a tela diz o que falta.
    private val yara by lazy { runCatching { YaraXEngine("yara_x_capi") }.onFailure { Log.w("Cerberus", "YARA-X indisponível", it) }.getOrNull() }
    private val base by lazy {
        ThreatBase(File(filesDir, "base"), File(cacheDir, "base").apply { mkdirs() }, yara, HashEngine(), "Cerberus/${BuildConfig.VERSION_NAME} (android)", BuildConfig.UPDATE_API)
    }
    private val _base = MutableStateFlow(BaseState())
    val baseState = _base.asStateFlow()
    private val baseLoaded = CompletableDeferred<Unit>()

    val scanner by lazy {
        // Itens de um APK são lidos para a memória do app, que no Android é curta.
        Scanner(listOfNotNull(TestFileEngine(), base.hashes, yara), ArchiveExpander(ArchiveLimits(maxEntrySize = 32L shl 20)), MAX_SCAN, workers = 2)
    }
    private val store by lazy { Store(this) }
    private val checker by lazy { FileChecker(this, inspector, scanner, ::known) }

    private val _apps = MutableStateFlow(AppsState())
    val apps = _apps.asStateFlow()
    private val _trusted = MutableStateFlow<Set<String>>(emptySet())
    val trusted = _trusted.asStateFlow()
    private val _blocked = MutableStateFlow<Set<String>>(emptySet())
    val blocked = _blocked.asStateFlow()
    private val _files = MutableStateFlow<FileCheck?>(null)
    val files = _files.asStateFlow()

    val updater by lazy { Updater(AndroidUpdates(this), scope, ReleaseClient(GITHUB_REPO, "Cerberus/${BuildConfig.VERSION_NAME} (android)", BuildConfig.UPDATE_API)) }
    private val _checkUpdates = MutableStateFlow(true)
    val checkUpdates = _checkUpdates.asStateFlow()
    private var checkedOnce = false

    /** Estados reais dos serviços, publicados por eles mesmos. */
    val guardRunning = MutableStateFlow(false)
    val firewallRunning = MutableStateFlow(false)

    private var analysis: Job? = null
    private var checking: Job? = null

    override fun onCreate() {
        super.onCreate()
        _trusted.value = store.trusted
        _blocked.value = store.blocked
        _checkUpdates.value = store.checkUpdates
        scope.launch(Dispatchers.IO) {
            _base.update { it.copy(stage = "Preparando a base") }
            val failed = runCatching { base.load() }.exceptionOrNull()
            publishBase(failed?.let { "A base não abriu: ${it.message}" })
            baseLoaded.complete(Unit)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_SERVICE, "Vigilância ligada", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_ALERT, "Ameaças e riscos", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    // Base de detecção --------------------------------------------------------------------

    /** Cada camada precisa reconhecer o arquivo de teste neste aparelho; carregar sem erro não prova que ela detecta. */
    private fun publishBase(error: String? = null) {
        val failed = SelfTest(listOfNotNull(base.hashes, yara)).run().onEach { Log.i("Cerberus", "Autoteste ${it.layer.label}: ${if (it.passed) "ok" else "falhou"}, ${it.message}") }
            .filterNot { it.passed }.joinToString { it.layer.label }
        _base.value = BaseState(base.info(), null, error ?: if (failed.isEmpty()) null else "Não passou no autoteste: $failed", yara != null)
    }

    fun updateBase(quiet: Boolean = false) {
        if (_base.value.stage != null) return
        _base.update { it.copy(stage = "Procurando uma base nova", error = null) }
        scope.launch(Dispatchers.IO) {
            val error = try {
                base.update { stage, f -> _base.update { it.copy(stage = if (f == null) stage else "$stage: ${(f * 100).toInt()}%") } }
                store.baseCheckedAt = System.currentTimeMillis()
                null
            } catch (e: IOException) {
                if (e is java.net.UnknownHostException || e is java.net.ConnectException) "Sem conexão com o GitHub" else e.message
            }
            publishBase(error.takeUnless { quiet })
        }
    }

    /** Espera a base abrir: analisar antes disso chamaria de limpo o que não foi comparado com nada. */
    suspend fun ready() = baseLoaded.await()

    /** App espião conhecido, pelo certificado ou pelo nome do pacote. */
    private fun known(app: InspectedApp): Threat? =
        if (app.system) null else base.apps.find(app.packageName, app.signerSha1)?.let { Threat(app.label, null, "", 0, listOf(it)) }

    /** Tudo que se sabe contra um app instalado. Num app, regra que só aponta indício geraria alarme demais. */
    suspend fun examine(app: InspectedApp): Threat? {
        ready()
        return known(app) ?: runCatching { inspector.scanFiles(app.packageName, scanner) }.getOrNull()?.takeIf { it.verdict == Verdict.MALICIOUS }
    }

    // Apps --------------------------------------------------------------------------------

    /** A leitura de permissões é rápida; [deep] também passa os arquivos de cada app pelos motores. */
    fun analyzeApps(deep: Boolean) {
        if (analysis?.isActive == true) return
        analysis = scope.launch(Dispatchers.IO) {
            try {
                // Ao voltar para o app a lista é conferida em silêncio; o andamento aparece só na primeira vez.
                val show = !deep && _apps.value.analyzedAt == null
                if (deep) _apps.update { it.copy(progress = 0 to 0) }
                val list = inspector.all { done, total -> if (show) _apps.update { it.copy(progress = done to total) } }
                ready()
                val known = list.mapNotNull { a -> known(a)?.let { a.packageName to it } }.toMap()
                val present = list.mapTo(HashSet()) { it.packageName }
                _apps.update { it.copy(apps = list, threats = it.threats.filterKeys(present::contains) + known) }
                if (deep) {
                    val targets = list.filterNot { it.system }
                    val found = mutableMapOf<String, Threat>()
                    targets.forEachIndexed { i, app ->
                        _apps.update { it.copy(progress = i to targets.size) }
                        examine(app)?.let { found[app.packageName] = it }
                    }
                    _apps.update { it.copy(threats = found) }
                }
                _apps.update { it.copy(analyzedAt = System.currentTimeMillis()) }
            } finally {
                _apps.update { it.copy(progress = null) }
            }
        }
    }

    fun put(app: InspectedApp, threat: Threat?) = _apps.update { s ->
        s.copy(
            apps = s.apps.filterNot { it.packageName == app.packageName } + app,
            threats = if (threat == null) s.threats - app.packageName else s.threats + (app.packageName to threat),
        )
    }

    fun forget(packageName: String) {
        _apps.update { s -> s.copy(apps = s.apps.filterNot { it.packageName == packageName }, threats = s.threats - packageName) }
        if (packageName in _blocked.value) setBlocked(packageName, false)
    }

    fun isTrusted(app: InspectedApp) = key(app) in _trusted.value

    fun setTrusted(app: InspectedApp, on: Boolean) {
        _trusted.update { if (on) it + key(app) else it - key(app) }
        store.trusted = _trusted.value
    }

    private fun key(app: InspectedApp) = "${app.packageName}|${app.signer}"

    fun needsAttention(state: AppsState): List<InspectedApp> =
        state.apps.filter { (it.report.level == RiskLevel.HIGH || it.packageName in state.threats) && !isTrusted(it) }

    // Vigilância de instalações ------------------------------------------------------------

    fun setGuard(on: Boolean) {
        store.guardOn = on
        val intent = Intent(this, GuardService::class.java)
        if (on) ContextCompat.startForegroundService(this, intent) else stopService(intent)
    }

    // Firewall -----------------------------------------------------------------------------

    fun setFirewall(on: Boolean) {
        store.firewallOn = on
        applyFirewall()
    }

    fun setBlocked(packageName: String, on: Boolean) {
        _blocked.update { if (on) it + packageName else it - packageName }
        store.blocked = _blocked.value
        if (store.firewallOn) applyFirewall()
    }

    val firewallWanted: Boolean get() = store.firewallOn

    private fun applyFirewall() {
        val intent = Intent(this, FirewallService::class.java)
        // Sem app escolhido não há túnel: um túnel vazio cortaria a internet de todos.
        if (store.firewallOn && _blocked.value.isNotEmpty()) ContextCompat.startForegroundService(this, intent.setAction(FirewallService.APPLY))
        else if (firewallRunning.value) startService(intent.setAction(FirewallService.STOP))
    }

    fun resumeServices() {
        if (store.guardOn) setGuard(true)
        if (store.firewallOn && android.net.VpnService.prepare(this) == null) applyFirewall()
    }

    // Atualização --------------------------------------------------------------------------

    /** Uma vez por abertura do app, e só com a tela aberta: os serviços em segundo plano não usam a internet. */
    fun checkUpdatesOnOpen() {
        if (checkedOnce) return
        checkedOnce = true
        scope.launch(Dispatchers.IO) {
            updater.clean()
            if (!_checkUpdates.value) return@launch
            updater.check(silent = true)
            ready()
            if (System.currentTimeMillis() - store.baseCheckedAt > DAY) updateBase(quiet = true)
        }
    }

    fun setCheckUpdates(on: Boolean) {
        _checkUpdates.value = on
        store.checkUpdates = on
    }

    // Arquivos -----------------------------------------------------------------------------

    fun checkFiles(uris: List<Uri>) = check { checker.check(uris, _files) }
    fun checkFolder(tree: Uri) = check { checker.checkTree(tree, _files) }
    fun cancelCheck() { checking?.cancel() }
    fun clearCheck() { checking?.cancel(); _files.value = null }

    private fun check(block: suspend () -> Unit) {
        checking?.cancel()
        checking = scope.launch(Dispatchers.IO) { ready(); block() }
    }

    companion object {
        private const val DAY = 86_400_000L
        const val MAX_SCAN = 256L shl 20
        const val CHANNEL_SERVICE = "servico"
        const val CHANNEL_ALERT = "alerta"
    }
}
