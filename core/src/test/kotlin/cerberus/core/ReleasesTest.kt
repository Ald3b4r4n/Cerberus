package cerberus.core

import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import cerberus.core.update.ReleaseClient
import cerberus.core.update.ReleaseInfo
import cerberus.core.update.SemVer
import cerberus.core.update.UpdatePlatform
import cerberus.core.update.Updater
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** Atualização completa contra um GitHub de mentira, em 127.0.0.1. */
class ReleasesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val pages = mutableMapOf<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val body = pages[x.requestURI.path]
            x.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
            body?.let { x.responseBody.write(it) }
            x.close()
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val payload = ByteArray(300_000) { (it % 251).toByte() }
    private val hash = payload.inputStream().sha256().toHex()

    @AfterTest fun stop() = server.stop(0)

    private fun publish(tag: String, digest: String? = "sha256:$hash", sums: String? = null, size: Int = payload.size, url: String = "$base/pacote") {
        val extra = sums?.let { pages["/sums"] = it.toByteArray(); """,{"name":"SHA256SUMS.txt","size":90,"browser_download_url":"$base/sums"}""" }.orEmpty()
        pages["/repos/a/b/releases/latest"] = """{"tag_name":"$tag","html_url":"https://github.com/a/b/releases/tag/$tag","author":{"login":"x"},"body":"Novidades",
            "assets":[{"name":"App-windows.msi","size":$size,"digest":${digest?.let { "\"$it\"" }},"browser_download_url":"$url"}$extra]}""".toByteArray()
        pages["/pacote"] = payload
    }

    private inner class Fake(override val version: String = "0.1.0", val onVerify: (File) -> Unit = {}) : UpdatePlatform {
        override val folder: File = tmp.newFolder()
        var installed: File? = null
        override fun pick(release: ReleaseInfo) = release.asset { it.endsWith("-windows.msi") }
        override fun verify(file: File) = onVerify(file)
        override fun install(file: File) { installed = file }
    }

    private fun updater(platform: UpdatePlatform) = Updater(platform, CoroutineScope(Dispatchers.Default), ReleaseClient("a/b", "teste", base))

    private inline fun <reified T : Updater.State> Updater.await(): T = runBlocking { withTimeout(10_000) { state.first { it is T } as T } }

    private fun download(platform: Fake): Updater.State {
        val u = updater(platform)
        u.check()
        u.download(u.await<Updater.State.Available>().release)
        return runBlocking { withTimeout(10_000) { u.state.first { it is Updater.State.Ready || it is Updater.State.Failed } } }
    }

    @Test fun `baixa, confere e entrega ao instalador`() {
        publish("v0.2.0", sums = "$hash  App-windows.msi\n")
        val p = Fake()
        val ready = assertIs<Updater.State.Ready>(download(p))
        assertEquals("App-windows.msi", ready.file.name)
        assertTrue(ready.file.readBytes().contentEquals(payload))
    }

    @Test fun `recusa arquivo adulterado e nao deixa nada no disco`() {
        publish("v0.2.0", digest = "sha256:" + "0".repeat(64))
        val p = Fake()
        assertEquals("O arquivo baixado não confere com o publicado", assertIs<Updater.State.Failed>(download(p)).message)
        assertEquals(0, p.folder.listFiles()!!.size)
    }

    @Test fun `recusa quando a lista de hashes discorda do GitHub`() {
        publish("v0.2.0", sums = "${"1".repeat(64)}  App-windows.msi")
        assertIs<Updater.State.Failed>(download(Fake()))
    }

    @Test fun `recusa versao publicada sem hash`() {
        publish("v0.2.0", digest = null)
        val p = Fake()
        assertTrue("SHA-256" in assertIs<Updater.State.Failed>(download(p)).message)
        assertEquals(0, p.folder.listFiles()!!.size)
    }

    @Test fun `aceita release antiga so com SHA256SUMS`() {
        publish("v0.2.0", digest = null, sums = "$hash *App-windows.msi")
        assertIs<Updater.State.Ready>(download(Fake()))
    }

    @Test fun `recusa arquivo maior que o anunciado`() {
        publish("v0.2.0", size = 1000)
        assertIs<Updater.State.Failed>(download(Fake()))
    }

    @Test fun `recusa endereco sem HTTPS`() {
        publish("v0.2.0", url = "http://exemplo.invalid/pacote")
        assertTrue("HTTPS" in assertIs<Updater.State.Failed>(download(Fake())).message)
    }

    @Test fun `recusa quando a conferencia do sistema falha`() {
        publish("v0.2.0")
        val p = Fake { throw IOException("Assinatura diferente") }
        assertEquals("Assinatura diferente", assertIs<Updater.State.Failed>(download(p)).message)
        assertEquals(0, p.folder.listFiles()!!.size)
    }

    @Test fun `mesma versao ou mais antiga nao oferece nada`() {
        for (tag in listOf("v0.1.0", "v0.0.9")) {
            publish(tag)
            updater(Fake()).let { it.check(); it.await<Updater.State.UpToDate>() }
        }
    }

    @Test fun `sem release publicada`() {
        updater(Fake()).let { it.check(); assertEquals("Nenhuma versão publicada ainda", it.await<Updater.State.Failed>().message) }
        assertNull(ReleaseClient("a/b", "teste", base).latest())
    }

    @Test fun versoes() {
        assertTrue(assertNotNull(SemVer.parse("v2.0.1")) > assertNotNull(SemVer.parse("2.0.0-debug")))
        assertTrue(SemVer.parse("0.10.0")!! > SemVer.parse("0.9.9")!!)
        assertEquals(SemVer(1, 2, 0), SemVer.parse("1.2"))
        assertNull(SemVer.parse("1.x"))
        assertNull(SemVer.parse("nightly"))
    }
}
