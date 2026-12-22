package cerberus.core.update

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

const val GITHUB_REPO = "Ald3b4r4n/Cerberus"

/** O que muda de um sistema para outro na hora de atualizar. */
interface UpdatePlatform {
    val version: String

    /** Pasta só de atualizações: é esvaziada a cada download. */
    val folder: File

    /** Pacote deste sistema na release, ou `null` quando a atualização é manual. */
    fun pick(release: ReleaseInfo): ReleaseAsset?

    /** Conferências além do SHA-256, como a assinatura do APK. Lança exceção para recusar. */
    fun verify(file: File) {}

    fun canInstall(): Boolean = true
    fun askPermission() {}
    fun install(file: File)
}

/**
 * Atualização pelo GitHub Releases: consulta a última versão, baixa o pacote do sistema, confere e
 * abre o instalador. Nada é baixado nem instalado sem o usuário pedir.
 */
class Updater(private val platform: UpdatePlatform, private val scope: CoroutineScope, private val client: ReleaseClient) {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val latest: SemVer) : State
        data class Available(val release: ReleaseInfo, val asset: ReleaseAsset?) : State
        data class Downloading(val release: ReleaseInfo, val progress: Float?) : State
        data class Ready(val release: ReleaseInfo, val file: File) : State
        data class Failed(val message: String, val release: ReleaseInfo? = null) : State
    }

    private var job: Job? = null
    private val _state = MutableStateFlow<State>(State.Idle)
    val state = _state.asStateFlow()

    val version: String get() = platform.version

    /** Na verificação silenciosa só uma versão nova aparece; falta de internet não vira aviso. */
    fun check(silent: Boolean = false) {
        val now = _state.value
        if (now is State.Checking || now is State.Downloading || now is State.Ready) return
        if (silent && now is State.Available) return
        job = scope.launch(Dispatchers.IO) {
            if (!silent) _state.value = State.Checking
            val result = runCatching { client.latest() }
            val release = result.getOrNull()
            val current = SemVer.parse(version)
            _state.value = when {
                release != null && current != null && release.version > current -> State.Available(release, platform.pick(release))
                silent -> State.Idle
                result.isFailure -> State.Failed(result.exceptionOrNull().let { e -> if (e is java.net.UnknownHostException || e is java.net.ConnectException) "Sem conexão com o GitHub" else e?.message ?: "Sem conexão com o GitHub" })
                release == null -> State.Failed("Nenhuma versão publicada ainda")
                else -> State.UpToDate(release.version)
            }
        }
    }

    fun download(release: ReleaseInfo) {
        val asset = platform.pick(release) ?: run {
            _state.value = State.Failed("Esta versão não tem pacote para este sistema", release)
            return
        }
        if (_state.value is State.Downloading) return
        _state.value = State.Downloading(release, null)
        job = scope.launch(Dispatchers.IO) {
            try {
                clean()
                // O nome vem da internet: só a última parte vale, para nunca sair da pasta.
                val target = File(platform.folder, File(asset.name.replace('\\', '/')).name)
                client.download(release, asset, target, { !isActive }) { p -> if (isActive) _state.value = State.Downloading(release, p) }
                try {
                    platform.verify(target)
                } catch (e: Exception) {
                    target.delete()
                    throw e
                }
                _state.value = State.Ready(release, target)
            } catch (e: CancellationException) {
                _state.value = State.Available(release, asset)
            } catch (e: Exception) {
                _state.value = State.Failed(if (e is IOException && e.message != null) e.message!! else "O download falhou", release)
            }
        }
    }

    fun cancel() { job?.cancel() }

    fun install(file: File) {
        try {
            platform.install(file)
        } catch (e: Exception) {
            _state.value = State.Failed(e.message ?: "Não foi possível abrir o instalador")
        }
    }

    fun canInstall(): Boolean = platform.canInstall()
    fun askPermission() = platform.askPermission()

    fun clean() { platform.folder.listFiles()?.forEach { it.delete() } }
}
