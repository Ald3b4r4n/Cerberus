package cerberus.desktop

import cerberus.core.behavior.BurstAlert
import cerberus.core.behavior.Decoys
import cerberus.core.engine.ThreatBase
import cerberus.core.engine.YaraXEngine
import cerberus.core.quarantine.ProtectedPaths
import cerberus.core.quarantine.Quarantine
import cerberus.core.quarantine.QuarantineItem
import cerberus.core.scan.FileTarget
import cerberus.core.scan.FileWalker
import cerberus.core.scan.HashEngine
import cerberus.core.scan.Layer
import cerberus.core.scan.ScanProgress
import cerberus.core.scan.ScanStage
import cerberus.core.scan.Scanner
import cerberus.core.scan.SelfTest
import cerberus.core.scan.SelfTestResult
import cerberus.core.scan.TestFileEngine
import cerberus.core.scan.Threat
import cerberus.core.scan.Verdict
import cerberus.core.startup.Signature
import cerberus.core.startup.StartupInspector
import cerberus.core.startup.StartupReview
import cerberus.core.startup.Trust
import cerberus.desktop.engine.ClamAvService
import cerberus.desktop.net.Connections
import cerberus.desktop.net.ProgramTraffic
import cerberus.desktop.net.WindowsFirewall
import cerberus.core.update.GITHUB_REPO
import cerberus.core.update.ReleaseClient
import cerberus.core.update.Updater
import cerberus.desktop.system.Signatures
import cerberus.desktop.system.StartupItems
import cerberus.desktop.ui.NativeDialogs
import cerberus.desktop.update.WindowsUpdates
import cerberus.desktop.watch.FolderWatcher
import cerberus.ui.Format
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class RulesState(val info: ThreatBase.Info = ThreatBase.Info(), val available: Boolean = true) {
    val count: Int get() = info.rules
}
data class Work(val stage: String, val fraction: Float?)
data class NetworkState(val firewallOn: Boolean = false, val blocked: Set<String> = emptySet(), val traffic: List<ProgramTraffic> = emptyList(), val loaded: Boolean = false)
data class Alert(val title: String, val text: String, val urgent: Boolean = false)
data class StartupState(val items: List<StartupReview> = emptyList(), val loading: Boolean = false, val loaded: Boolean = false)

enum class ScanKind(val title: String, val text: String) {
    QUICK("Rápida", "Downloads, Área de Trabalho, temporários e tudo que está em execução ou abre com o Windows."),
    FULL("Completa", "Todos os discos do computador. Pode levar horas; dá para continuar usando o PC."),
}

/** Liga os motores à interface. Tudo que demora roda fora da thread da tela. */
class Controller(private val dirs: AppDirs) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = SettingsFile(dirs.settings)
    private val _settings = MutableStateFlow(store.load())
    val settings = _settings.asStateFlow()

    private val yara: YaraXEngine? = AppDirs.nativeDir?.let { dir -> runCatching { YaraXEngine(File(dir, "yara_x_capi.dll").absolutePath) }.getOrNull() }
    private val base = ThreatBase(dirs.base, dirs.temp, yara, HashEngine(), "Cerberus/${BuildInfo.VERSION} (windows)", BuildInfo.UPDATE_API, cleanSamples = WindowsShell::cleanSamples)
    private val clam = ClamAvService(dirs.clamAv, dirs.temp)
    private val engines = listOfNotNull(TestFileEngine(), base.hashes, yara, clam)
    private val scanner = Scanner(engines)
    private val vault = Quarantine(dirs.quarantine, ProtectedPaths.windows())

    private val _rules = MutableStateFlow(RulesState(available = yara != null))
    val rules = _rules.asStateFlow()
    private val _rulesWork = MutableStateFlow<Work?>(null)
    val rulesWork = _rulesWork.asStateFlow()
    private val _clamState = MutableStateFlow(clam.state)
    val clamState = _clamState.asStateFlow()
    private val _clamWork = MutableStateFlow<Work?>(null)
    val clamWork = _clamWork.asStateFlow()
    private val _selfTest = MutableStateFlow<List<SelfTestResult>?>(null)
    val selfTest = _selfTest.asStateFlow()

    private val progress = MutableStateFlow(ScanProgress(running = false))
    val scan = progress.asStateFlow()
    private var scanJob: Job? = null

    /** Ameaças encontradas que ainda esperam uma decisão. */
    private val _pending = MutableStateFlow<List<Threat>>(emptyList())
    val pending = _pending.asStateFlow()
    private val _quarantine = MutableStateFlow<List<QuarantineItem>>(emptyList())
    val quarantine = _quarantine.asStateFlow()

    private val _watched = MutableStateFlow<List<File>>(emptyList())
    val watched = _watched.asStateFlow()
    private var watcher: FolderWatcher? = null
    private var decoys: Decoys? = null
    private val arrivals = Channel<File>(Channel.UNLIMITED)

    private val _network = MutableStateFlow(NetworkState())
    val network = _network.asStateFlow()
    private val warnedConnections = HashSet<Pair<String, String>>()
    private val _firewallBusy = MutableStateFlow<String?>(null)
    val firewallBusy = _firewallBusy.asStateFlow()

    private val _startup = MutableStateFlow(StartupState())
    /** O que abre sozinho com o Windows. */
    val startup = _startup.asStateFlow()
    private val startupLock = Mutex()
    private val inspector = StartupInspector(
        System.getenv("SystemRoot") ?: "C:\\Windows",
        listOfNotNull(System.getenv("TEMP"), System.getenv("PUBLIC"), WindowsShell.downloads?.path, System.getenv("SystemRoot")?.let { "$it\\Temp" }),
    )
    private val _signatures = MutableStateFlow<Map<String, Signature>>(emptyMap())
    /** Assinatura digital dos arquivos que esperam decisão, pelo caminho em minúsculas. */
    val signatures = _signatures.asStateFlow()

    private val _alerts = MutableSharedFlow<Alert>(extraBufferCapacity = 16)
    /** Avisos para a bandeja do Windows. */
    val alerts = _alerts.asSharedFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** Respostas curtas a uma ação do usuário, mostradas na janela. */
    val messages = _messages.asSharedFlow()

    private val _quit = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** O instalador só consegue trocar os arquivos com o Cerberus fechado. */
    val quitRequests = _quit.asSharedFlow()
    val updater = Updater(WindowsUpdates(dirs.updates) { _quit.tryEmit(Unit) }, scope, ReleaseClient(GITHUB_REPO, "Cerberus/${BuildInfo.VERSION} (windows)", BuildInfo.UPDATE_API))

    val dataDir: File get() = dirs.root

    init {
        scope.launch(Dispatchers.IO) {
            refreshQuarantine()
            _rulesWork.value = Work("Preparando a base de detecção", null)
            runCatching { base.load() }.onFailure { say("A base de detecção não abriu: ${it.message}") }
            _rulesWork.value = null
            refreshRules()
            if (System.currentTimeMillis() - _settings.value.lastUpdateCheck > DAY) updateRules(quiet = true)
        }
        scope.launch(Dispatchers.IO) { restartWatcher() }
        scope.launch(Dispatchers.IO) { for (file in arrivals) inspectArrival(file) }
        scope.launch(Dispatchers.IO) { refreshNetwork() }
        scope.launch {
            while (isActive) {
                delay(60_000)
                withContext(Dispatchers.IO) { watchConnections() }
                if (_settings.value.scanIsDue(System.currentTimeMillis()) && rules.value.count > 0 && scanJob?.isActive != true) {
                    change { it.copy(lastScheduledScan = System.currentTimeMillis()) }
                    startScan(ScanKind.QUICK)
                }
            }
        }
        if (_settings.value.useClamAv && clam.state != ClamAvService.State.NOT_INSTALLED) startClamAv()
        scope.launch {
            while (isActive) {
                if (_settings.value.checkForUpdates) updater.check(silent = true)
                delay(6 * 3_600_000L)
                updateRules(quiet = true)
            }
        }
    }

    init {
        scope.launch {
            updater.state.filterIsInstance<Updater.State.Available>().map { it.release.version }.distinctUntilChanged()
                .collect { _alerts.tryEmit(Alert("Cerberus $it disponível", "Abra o Cerberus para atualizar.")) }
        }
    }

    fun change(block: (Settings) -> Settings) {
        _settings.update(block)
        val now = _settings.value
        scope.launch(Dispatchers.IO) { runCatching { store.save(now) } }
    }

    private fun log(kind: ActivityKind, text: String, detail: String? = null) =
        change { it.copy(activity = (listOf(Activity(System.currentTimeMillis(), kind, text, detail)) + it.activity).take(60)) }

    private fun say(text: String) { _messages.tryEmit(text) }

    // Regras -------------------------------------------------------------------------------

    private fun refreshRules() {
        _rules.value = RulesState(base.info(), yara != null)
    }

    fun updateRules(quiet: Boolean = false) {
        if (_rulesWork.value != null) return
        _rulesWork.value = Work("Procurando uma base nova", null)
        scope.launch(Dispatchers.IO) {
            try {
                when (val r = base.update { stage, f -> _rulesWork.value = Work(stage, f) }) {
                    is ThreatBase.Result.AlreadyLatest -> if (!quiet) say("A base já é a mais recente")
                    is ThreatBase.Result.Updated -> {
                        log(ActivityKind.UPDATE, "Base atualizada", "${Format.plural(r.info.rules, "regra", "regras")} e ${Format.plural(r.info.hashes, "arquivo conhecido", "arquivos conhecidos")}")
                        if (!quiet) say("Base atualizada")
                    }
                }
                change { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
            } catch (e: IOException) {
                if (!quiet) say("Não consegui atualizar a base: ${e.message}")
            } finally {
                _rulesWork.value = null
                refreshRules()
            }
        }
    }

    fun rollBackRules() {
        scope.launch(Dispatchers.IO) {
            try {
                base.rollBack()
                say("Base anterior restaurada")
            } catch (e: IOException) {
                say(e.message ?: "Não consegui voltar à base anterior")
            }
            refreshRules()
        }
    }

    fun runSelfTest() {
        scope.launch(Dispatchers.IO) { _selfTest.value = SelfTest(engines.filter { it !== clam || clam.ready }).run() }
    }

    // ClamAV -------------------------------------------------------------------------------

    fun installClamAv() = clamWork("Preparando o ClamAV") { stage ->
        clam.install(stage)
        stage("Carregando a base na memória", null)
        clam.start()
        change { it.copy(useClamAv = true) }
        log(ActivityKind.UPDATE, "ClamAV ativado")
    }

    fun startClamAv() = clamWork("Carregando a base na memória") {
        clam.start()
        change { it.copy(useClamAv = true) }
    }

    fun stopClamAv() = clamWork("Desligando o ClamAV") {
        clam.stop()
        change { it.copy(useClamAv = false) }
    }

    fun updateClamAv() = clamWork("Atualizando a base do ClamAV") { stage ->
        val wasRunning = clam.ready
        if (wasRunning) clam.stop()
        clam.updateDatabase(stage)
        if (wasRunning) clam.start()
    }

    fun removeClamAv() = clamWork("Removendo o ClamAV") {
        clam.uninstall()
        change { it.copy(useClamAv = false) }
    }

    private fun clamWork(stage: String, block: ((String, Float?) -> Unit) -> Unit) {
        if (_clamWork.value != null) return
        _clamWork.value = Work(stage, null)
        scope.launch(Dispatchers.IO) {
            try {
                block { s, f -> _clamWork.value = Work(s, f) }
            } catch (e: IOException) {
                say(e.message ?: "O ClamAV falhou")
            } finally {
                _clamWork.value = null
                _clamState.value = clam.state
            }
        }
    }

    // Análise ------------------------------------------------------------------------------

    fun startScan(kind: ScanKind) = startScan {
        when (kind) {
            ScanKind.QUICK -> quickStages()
            ScanKind.FULL -> listOf(ScanStage("", File.listRoots().filter { it.totalSpace > 0 }.toList()))
        }
    }

    fun startScan(files: List<File>) = startScan { listOf(ScanStage("", files)) }

    fun pickFolder(title: String, onPicked: (File) -> Unit) {
        scope.launch(Dispatchers.IO) { NativeDialogs.pickFolder(title)?.let(onPicked) }
    }

    /** Do mais urgente para o menos: o que já está rodando, o que vai rodar de novo e as pastas mais visadas. */
    private suspend fun quickStages(): List<ScanStage> {
        progress.update { it.copy(stage = "Listando programas em execução e de inicialização") }
        val folders = (listOfNotNull(WindowsShell.downloads, WindowsShell.desktop, System.getenv("TEMP")?.let(::File)) + WindowsShell.startup).filter { it.isDirectory }
        // Um arquivo que já está dentro de uma das pastas, ou em uma etapa anterior, não entra duas vezes.
        val seen = HashSet<String>()
        fun List<File>.fresh() = filter { f -> f.isFile && folders.none { f.toPath().startsWith(it.toPath()) } && seen.add(f.path.lowercase()) }
        val running = ProcessHandle.allProcesses().map { it.info().command().orElse(null) }.toList().filterNotNull().map(::File).fresh()
        val startup = loadStartup().mapNotNull { it.item.program }.map(::File).fresh()
        return listOf(ScanStage("Programas em execução", running), ScanStage("Programas que abrem com o Windows", startup), ScanStage("Pastas mais visadas", folders))
    }

    /** Uma pasta excluída não impede que o usuário analise de propósito algo dentro dela. */
    private fun walkerFor(roots: List<File>): FileWalker {
        val excluded = _settings.value.excludedFolders.map(::File).filter { e -> roots.none { it.absoluteFile.toPath().startsWith(e.absoluteFile.toPath()) } }
        return FileWalker(excluded + dirs.root)
    }

    private fun startScan(stages: suspend () -> List<ScanStage>) {
        if (scanJob?.isActive == true) return
        progress.value = ScanProgress()
        scanJob = scope.launch {
            try {
                val plan = withContext(Dispatchers.IO) { stages() }
                scanner.scanStages(plan, walkerFor(plan.flatMap { it.roots }), progress)
            } finally {
                finishScan()
            }
        }
    }

    fun cancelScan() { scanJob?.cancel() }

    private fun finishScan() {
        // Parar ainda na preparação não chega a passar pelo motor, que é quem encerra o andamento.
        progress.update { if (it.running) it.copy(running = false, stage = null, cancelled = true, finishedAt = System.currentTimeMillis()) else it }
        val p = progress.updateAndTrim()
        addPending(p.threats)
        examine(p.threats)
        val duration = (p.finishedAt ?: System.currentTimeMillis()) - p.startedAt
        if (!p.cancelled) {
            change { it.copy(lastScan = LastScan(System.currentTimeMillis(), p.scanned, p.threats.size, p.skippedCount, duration)) }
            log(
                ActivityKind.SCAN,
                if (p.scanned == 0L) "Análise sem arquivos para verificar" else if (p.threats.isEmpty()) "Análise concluída sem ameaças" else "Análise encontrou " + Format.plural(p.threats.size, "ameaça", "ameaças"),
                "${Format.plural(p.scanned, "arquivo", "arquivos")} em ${Format.duration(duration)}",
            )
            if (p.threats.isNotEmpty()) _alerts.tryEmit(Alert("Ameaças encontradas", Format.plural(p.threats.size, "arquivo precisa", "arquivos precisam") + " da sua decisão", true))
        }
    }

    /** Tira do resultado o que o usuário já marcou como confiável. */
    private fun MutableStateFlow<ScanProgress>.updateAndTrim(): ScanProgress {
        update { p -> p.copy(threats = p.threats.filterNot(::isIgnored)) }
        return value
    }

    private fun isIgnored(t: Threat) = _settings.value.let { t.sha256 in it.trusted || (t.unwanted && !it.warnUnwanted) }

    private fun addPending(threats: List<Threat>) = _pending.update { old ->
        (old + threats.filterNot(::isIgnored)).distinctBy { it.path }.filter { it.container == null || File(it.container!!).exists() }
    }

    /** Descobre quem assinou os arquivos detectados e o que os faz abrir com o Windows. */
    private fun examine(threats: List<Threat>) {
        val files = threats.mapNotNull { it.container }.distinct().map(::File)
        if (files.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val found = Signatures.of(files)
            _signatures.update { old -> old + found.mapKeys { it.key.path.lowercase() } }
            if (!_startup.value.loaded) loadStartup()
        }
    }

    // Inicialização ------------------------------------------------------------------------

    fun refreshStartup() { scope.launch(Dispatchers.IO) { loadStartup() } }

    private suspend fun loadStartup(): List<StartupReview> = startupLock.withLock {
        _startup.update { it.copy(loading = true) }
        try {
            val items = StartupItems.load()
            val signed = Signatures.of(items.filter { it.exists }.map { File(it.program!!) }).mapKeys { it.key.path.lowercase() }
            val reviews = items.map { inspector.review(it, it.program?.let { p -> signed[p.lowercase()] } ?: Signature(Trust.UNKNOWN)) }
            _startup.value = StartupState(reviews, loaded = true)
            reviews
        } finally {
            _startup.update { it.copy(loading = false) }
        }
    }

    fun setStartup(review: StartupReview, enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            try {
                switchStartup(review, enabled)
            } catch (e: com.sun.jna.platform.win32.Win32Exception) {
                say("O Windows não aplicou a mudança")
            }
        }
    }

    private fun switchStartup(review: StartupReview, enabled: Boolean) {
        StartupItems.setEnabled(review.item, enabled)
        log(ActivityKind.STARTUP, "${review.item.name} ${if (enabled) "voltou a abrir" else "não abre mais"} com o Windows", review.item.program)
        _startup.update { s ->
            s.copy(items = s.items.map { if (it.item.key == review.item.key) inspector.review(it.item.copy(enabled = enabled), it.signature) else it })
        }
    }

    /** O usuário reconhece o item; se o comando mudar, ele volta a aparecer como aviso. */
    fun recognizeStartup(review: StartupReview) = change { it.copy(knownStartup = it.knownStartup + review.item.key) }

    fun openWindowsStartup() {
        runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI("ms-settings:startupapps")) }.onFailure { say("Abra Configurações, Aplicativos, Inicialização") }
    }

    // Decisões sobre ameaças ---------------------------------------------------------------

    fun isolate(threats: List<Threat>) {
        scope.launch(Dispatchers.IO) {
            var done = 0
            for (t in threats.distinctBy { it.container }) {
                try {
                    vault.add(t)
                    done++
                    log(ActivityKind.QUARANTINE, "${File(t.container!!).name} foi isolado", t.name)
                    _pending.update { list -> list.filterNot { it.container == t.container } }
                    stopStarting(t.container!!)
                } catch (e: IOException) {
                    say("${File(t.container ?: t.path).name}: ${e.message}")
                }
            }
            if (done > 0) say(Format.plural(done, "arquivo isolado", "arquivos isolados"))
            refreshQuarantine()
        }
    }

    /** Isolar o arquivo e deixar a entrada que o abria só trocaria a ameaça por um erro a cada início. */
    private fun stopStarting(path: String) = _startup.value.items
        .filter { it.item.switchable && it.item.enabled && it.item.program.equals(path, true) }
        .forEach { runCatching { switchStartup(it, false) } }

    /** Só para as capturas de tela: mostra dados de exemplo sem gravar nada perigoso no disco. */
    internal fun showExample(threats: List<Threat>, items: List<QuarantineItem>, startup: List<StartupReview>, signatures: Map<String, Signature>) {
        _pending.value = threats
        _quarantine.value = items
        _startup.value = StartupState(startup, loaded = true)
        _signatures.value = signatures
    }

    fun trust(threat: Threat) {
        change { it.copy(trusted = it.trusted + (threat.sha256 to File(threat.path).name)) }
        _pending.update { list -> list.filterNot { it.sha256 == threat.sha256 } }
        say("O Cerberus não vai mais avisar sobre este arquivo")
    }

    fun distrust(sha256: String) = change { it.copy(trusted = it.trusted - sha256) }

    fun restore(item: QuarantineItem) {
        scope.launch(Dispatchers.IO) {
            try {
                // Sem isto a vigilância isolaria o arquivo de novo logo após a volta.
                change { it.copy(trusted = it.trusted + (item.sha256 to File(item.originalPath).name)) }
                val file = vault.restore(item.id)
                log(ActivityKind.RESTORE, "${file.name} voltou ao lugar", item.threatName)
                say("Restaurado em ${file.parent}")
            } catch (e: IOException) {
                distrust(item.sha256)
                say(e.message ?: "Não consegui restaurar")
            }
            refreshQuarantine()
        }
    }

    fun deleteForever(items: List<QuarantineItem>) {
        scope.launch(Dispatchers.IO) {
            items.forEach { runCatching { vault.delete(it.id) } }
            say(Format.plural(items.size, "arquivo apagado", "arquivos apagados"))
            refreshQuarantine()
        }
    }

    private fun refreshQuarantine() { _quarantine.value = vault.items() }

    // Vigilância de pastas ------------------------------------------------------------------

    val defaultFolders: List<File> get() = listOfNotNull(WindowsShell.downloads, WindowsShell.desktop)

    fun setWatching(on: Boolean) {
        change { it.copy(watchEnabled = on) }
        scope.launch(Dispatchers.IO) { restartWatcher() }
    }

    fun setWatchFolders(folders: List<File>) {
        change { it.copy(watchFolders = folders.map(File::getPath).distinct()) }
        scope.launch(Dispatchers.IO) { restartWatcher() }
    }

    fun setDecoys(on: Boolean) {
        change { it.copy(decoys = on) }
        scope.launch(Dispatchers.IO) { restartWatcher() }
    }

    fun setExcludedFolders(folders: List<File>) {
        change { it.copy(excludedFolders = folders.map(File::getPath).distinct()) }
        scope.launch(Dispatchers.IO) { restartWatcher() }
    }

    @Synchronized
    private fun restartWatcher() {
        stopWatcher()
        val s = _settings.value
        if (s.watchEnabled) {
            val folders = s.watchFolders?.map(::File) ?: defaultFolders
            decoys = if (s.decoys) Decoys(folders).also { it.plant() } else null
            watcher = FolderWatcher(
                folders, s.excludedFolders.map(::File) + dirs.root, { arrivals.trySend(it) }, ::onBurst,
                decoys = decoys, onDecoy = ::onDecoy,
            )
        }
        _watched.value = watcher?.active.orEmpty()
    }

    /** As iscas só servem com a vigilância ligada, então saem junto com ela. */
    @Synchronized
    private fun stopWatcher() {
        watcher?.close()
        watcher = null
        decoys?.remove()
        decoys = null
    }

    private fun onDecoy(file: File) {
        log(ActivityKind.ALERT, "Um arquivo-isca foi alterado", file.path)
        _alerts.tryEmit(Alert("Possível sequestro de arquivos", "Algo mexeu em um arquivo-isca em ${file.parentFile?.name}. Se não foi você, desligue o computador da rede.", true))
    }

    private fun inspectArrival(file: File) {
        val threat = try {
            scanner.scan(FileTarget(file)).threat
        } catch (e: IOException) {
            null
        } ?: return
        if (isIgnored(threat)) return
        // Uma regra de padrões pode errar; uma assinatura válida é motivo para perguntar antes. Lista de hashes e ClamAV identificam o arquivo exato.
        val signature = Signatures.of(file)
        val guess = threat.detections.filter { it.verdict == Verdict.MALICIOUS }.all { it.layer == Layer.YARA }
        val ask = guess && signature.trust == Trust.VALID
        log(ActivityKind.THREAT, "${file.name} parece perigoso", threat.name)
        if (_settings.value.autoQuarantine && threat.verdict == Verdict.MALICIOUS && !ask) {
            try {
                vault.add(threat)
                log(ActivityKind.QUARANTINE, "${file.name} foi isolado", threat.name)
                refreshQuarantine()
                _alerts.tryEmit(Alert("Ameaça isolada", "${file.name} foi para a quarentena. Dá para restaurar se for engano.", true))
                return
            } catch (e: IOException) {
                // Segue para a lista de pendências, onde o usuário decide.
            }
        }
        addPending(listOf(threat))
        examine(listOf(threat))
        _alerts.tryEmit(Alert("Arquivo suspeito", "${file.name} chegou em ${file.parentFile?.name}. Abra o Cerberus para decidir.", true))
    }

    private fun onBurst(alert: BurstAlert) {
        val text = "${Format.plural(alert.files, "arquivo mudou", "arquivos mudaram")} em ${alert.windowSeconds} s com conteúdo que parece criptografado"
        log(ActivityKind.ALERT, "Muitos arquivos alterados de uma vez", alert.samples.firstOrNull())
        _alerts.tryEmit(Alert("Possível sequestro de arquivos", "$text. Se não foi você, desligue o computador da rede.", true))
    }

    // Rede ----------------------------------------------------------------------------------

    fun refreshNetwork() {
        val status = runCatching { WindowsFirewall.status() }.getOrNull()
        val traffic = runCatching { Connections.current() }.getOrDefault(emptyList()).map { t ->
            t.copy(reported = t.remotes.mapNotNull { ip -> base.network.find(ip)?.let { ip to it } }.toMap())
        }.sortedByDescending { it.reported.isNotEmpty() }
        _network.update { it.copy(status?.enabled ?: it.firewallOn, status?.blocked ?: it.blocked, traffic, true) }
    }

    /** Avisa uma vez por programa e endereço. É um indício: endereços mudam de dono e as listas atrasam. */
    private fun watchConnections() {
        refreshNetwork()
        for (t in _network.value.traffic) for ((ip, why) in t.reported) {
            if (!warnedConnections.add(t.program.path.lowercase() to ip)) continue
            log(ActivityKind.ALERT, "${t.program.name} conversa com um endereço denunciado", "$ip. $why")
            _alerts.tryEmit(Alert("${t.program.name} usa um endereço denunciado", "$why. Veja em Rede.", true))
        }
    }

    suspend fun followNetwork() = withContext(Dispatchers.IO) {
        while (isActive) {
            refreshNetwork()
            delay(2500)
        }
    }

    fun setBlocked(program: File, blocked: Boolean) {
        if (_firewallBusy.value != null) return
        _firewallBusy.value = program.path.lowercase()
        scope.launch(Dispatchers.IO) {
            try {
                WindowsFirewall.setBlocked(program, blocked)
                log(ActivityKind.FIREWALL, if (blocked) "${program.name} sem acesso à rede" else "${program.name} voltou a acessar a rede")
            } catch (e: IOException) {
                say(e.message ?: "O Windows não aplicou a mudança")
            } catch (e: IllegalArgumentException) {
                say(e.message ?: "Programa inválido")
            } finally {
                refreshNetwork()
                _firewallBusy.value = null
            }
        }
    }

    override fun close() {
        scope.cancel(CancellationException("Encerrando"))
        stopWatcher()
        clam.close()
        yara?.close()
    }

    private companion object {
        const val DAY = 24 * 3_600_000L
    }
}
