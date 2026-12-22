package cerberus.core.behavior

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Arquivos-isca: documentos sem valor que ninguém tem motivo para alterar. Um sequestrador de
 * arquivos mexe em todos, então a primeira mudança numa isca já é um sinal, muito antes de a
 * quantidade de arquivos alterados chamar atenção.
 *
 * Só cria arquivo novo e só apaga o que continua exatamente como foi criado.
 */
class Decoys(val folders: List<File>) {
    /** Um nome vem antes e outro depois dos demais em ordem alfabética, que é como as pastas costumam ser percorridas. */
    val files: List<File> = folders.flatMap { f -> NAMES.map { File(f, it) } }
    private val paths: Set<Path> = files.map { it.absoluteFile.toPath().normalize() }.toSet()

    operator fun contains(path: Path): Boolean = path in paths

    /** Cria as iscas que faltam e devolve as que estão prontas. */
    fun plant(): List<File> = files.filter { file ->
        if (!file.parentFile.isDirectory) return@filter false
        try {
            Files.write(file.toPath(), CONTENT, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            runCatching { Files.setAttribute(file.toPath(), "dos:hidden", true) }
        } catch (e: IOException) {
            // Já existe ou a pasta não aceita gravação: vale o que estiver lá, se for mesmo uma isca.
        }
        intact(file)
    }

    fun remove() = files.forEach { if (intact(it)) runCatching { Files.deleteIfExists(it.toPath()) } }

    fun intact(file: File): Boolean = try {
        file.length() == CONTENT.size.toLong() && file.readBytes().contentEquals(CONTENT)
    } catch (e: IOException) {
        false
    }

    private companion object {
        val NAMES = listOf("!cerberus-isca.docx", "~cerberus-isca.xlsx")
        val CONTENT: ByteArray = (
            "Este arquivo é uma isca do Cerberus. Ele não tem nenhum valor: serve só para avisar se algum programa " +
                "começar a alterar seus documentos sem permissão. Para remover, desligue os arquivos-isca nos Ajustes do Cerberus.\r\n"
            ).repeat(40).toByteArray()
    }
}
