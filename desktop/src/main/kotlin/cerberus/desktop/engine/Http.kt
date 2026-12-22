package cerberus.desktop.engine

import cerberus.core.scan.toHex
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration

/** Downloads só por HTTPS, com tamanho máximo e SHA-256 conferido antes de o arquivo ser usado. */
object Http {
    private val client by lazy {
        HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build()
    }

    private fun request(url: String): HttpRequest {
        require(url.startsWith("https://")) { "Só HTTPS é aceito" }
        return HttpRequest.newBuilder(URI(url)).header("User-Agent", "Cerberus").timeout(Duration.ofSeconds(30)).build()
    }

    fun text(url: String): String {
        val r = send { client.send(request(url), HttpResponse.BodyHandlers.ofString()) }
        if (r.statusCode() != 200) throw IOException("O servidor respondeu ${r.statusCode()}")
        return r.body()
    }

    fun download(url: String, to: File, sha256: String, maxSize: Long, onProgress: (Float) -> Unit = {}) {
        val r = send { client.send(request(url), HttpResponse.BodyHandlers.ofInputStream()) }
        r.body().use { input ->
            if (r.statusCode() != 200) throw IOException("O servidor respondeu ${r.statusCode()}")
            val total = r.headers().firstValueAsLong("Content-Length").orElse(-1)
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L
            to.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    done += n
                    if (done > maxSize) throw IOException("Arquivo maior que o esperado")
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                    if (total > 0) onProgress(done.toFloat() / total)
                }
            }
            if (!md.digest().toHex().equals(sha256, ignoreCase = true)) {
                to.delete()
                throw IOException("O arquivo baixado não confere com o original")
            }
        }
    }

    private fun <T> send(block: () -> T): T = try {
        block()
    } catch (e: java.net.ConnectException) {
        throw IOException("Sem conexão com a internet", e)
    } catch (e: java.net.http.HttpTimeoutException) {
        throw IOException("O servidor demorou demais para responder", e)
    } catch (e: InterruptedException) {
        throw java.util.concurrent.CancellationException("Cancelado")
    }
}
