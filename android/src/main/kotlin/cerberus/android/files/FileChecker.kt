package cerberus.android.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import cerberus.android.CerberusApp
import cerberus.android.apps.AppInspector
import cerberus.android.apps.InspectedApp
import cerberus.core.scan.ArchiveExpander
import cerberus.core.scan.FileTarget
import cerberus.core.scan.ScanTarget
import cerberus.core.scan.Scanner
import cerberus.core.scan.Threat
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class FileCheck(
    val running: Boolean = true,
    val checked: Int = 0,
    val current: String = "",
    val threats: List<Threat> = emptyList(),
    /** APKs encontrados, já com a avaliação de risco. */
    val packages: List<InspectedApp> = emptyList(),
    val failed: Int = 0,
) {
    /** Só o que foi lido por inteiro pode ser chamado de limpo. */
    val read: Int get() = (checked - failed).coerceAtLeast(0)
}

private class UriTarget(private val context: Context, private val uri: Uri, override val path: String, override val size: Long) : ScanTarget {
    override fun open(): InputStream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(path)
}

/** Analisa o que o usuário escolheu ou compartilhou. Só lê: nunca altera nem apaga o original. */
class FileChecker(private val context: Context, private val inspector: AppInspector, private val scanner: Scanner, private val known: (InspectedApp) -> Threat?) {

    suspend fun check(uris: List<Uri>, state: MutableStateFlow<FileCheck?>) = run(state) {
        for (uri in uris) one(uri, nameOf(uri), state)
    }

    suspend fun checkTree(tree: Uri, state: MutableStateFlow<FileCheck?>) = run(state) {
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to ""))
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (folder, prefix) = pending.removeLast()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder)
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
            val rows = context.contentResolver.query(children, columns, null, null, null)?.use { c ->
                buildList { while (c.moveToNext()) add(Row(c.getString(0), c.getString(1).orEmpty(), c.getString(2).orEmpty())) }
            }
            if (rows == null) {
                state.update { it?.copy(failed = it.failed + 1) }
                continue
            }
            for (row in rows) {
                if (row.mime == DocumentsContract.Document.MIME_TYPE_DIR) pending.addLast(row.id to "$prefix${row.name}/")
                else one(DocumentsContract.buildDocumentUriUsingTree(tree, row.id), prefix + row.name, state)
            }
        }
    }

    private class Row(val id: String, val name: String, val mime: String)

    private suspend fun run(state: MutableStateFlow<FileCheck?>, block: suspend () -> Unit) {
        state.value = FileCheck()
        try {
            block()
        } catch (e: SecurityException) {
            state.update { it?.copy(failed = it.failed + 1) }
        } finally {
            state.update { it?.copy(running = false, current = "") }
        }
    }

    private suspend fun one(uri: Uri, name: String, state: MutableStateFlow<FileCheck?>) {
        currentCoroutineContext().ensureActive()
        state.update { it?.copy(current = name) }
        try {
            val size = realSize(uri)
            if (size <= CerberusApp.MAX_SCAN) return copied(uri, name, state)
            // Grande demais para copiar: só a lista de hashes o vê, e ele conta como não lido por inteiro.
            val result = scanner.scan(UriTarget(context, uri, name, size))
            state.update { it?.copy(checked = it.checked + 1, threats = it.threats + listOfNotNull(result.threat), failed = it.failed + if (result.skipped != null) 1 else 0) }
        } catch (e: IOException) {
            state.update { it?.copy(checked = it.checked + 1, failed = it.failed + 1) }
        } catch (e: SecurityException) {
            state.update { it?.copy(checked = it.checked + 1, failed = it.failed + 1) }
        }
    }

    private fun open(uri: Uri): InputStream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    /**
     * O tamanho que o outro app informa pode faltar ou vir zerado, e os motores usam o tamanho para
     * decidir o que ler: um "0" errado faria o arquivo passar por limpo sem ter sido lido.
     */
    private fun realSize(uri: Uri): Long {
        val known = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1
        if (known > 0) return known
        return open(uri).use { input ->
            val buffer = ByteArray(1 shl 16)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
            }
            total
        }
    }

    /** O YARA-X e o leitor de APK do Android precisam de um arquivo próprio: a cópia sai logo em seguida. */
    private fun copied(uri: Uri, name: String, state: MutableStateFlow<FileCheck?>) {
        val copy = File.createTempFile("analise", ".apk", context.cacheDir)
        try {
            open(uri).use { i -> copy.outputStream().use { i.copyTo(it) } }
            val result = scanner.scan(FileTarget(copy))
            val threat = result.threat?.let { it.copy(path = it.path.replace(copy.path, name), container = null) }
            // Pelo conteúdo, não pelo nome: um APK renomeado continua sendo um APK.
            val app = if (ArchiveExpander.isZip(FileTarget(copy))) inspector.archive(copy) else null
            val unread = result.skipped != null || (app == null && name.endsWith(".apk", ignoreCase = true))
            state.update {
                it?.copy(checked = it.checked + 1, threats = it.threats + listOfNotNull(threat ?: app?.let(known)), packages = it.packages + listOfNotNull(app), failed = it.failed + if (unread) 1 else 0)
            }
        } finally {
            copy.delete()
        }
    }

    private fun nameOf(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "arquivo"
}
