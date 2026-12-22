package cerberus.desktop

import cerberus.core.behavior.BurstAlert
import cerberus.desktop.net.Connections
import cerberus.desktop.net.WindowsFirewall
import cerberus.core.behavior.Decoys
import cerberus.core.startup.StartupSource
import cerberus.core.startup.Trust
import cerberus.desktop.system.PowerShell
import cerberus.desktop.system.Signatures
import cerberus.desktop.system.StartupItems
import cerberus.desktop.update.WindowsUpdates
import cerberus.desktop.watch.FolderWatcher
import cerberus.ui.Format
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class WindowsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `texto vira literal no powershell mesmo com aspas curvas`() {
        assertEquals("'C:\\a\u2019\u2019; calc \u2018\u2018b''.exe'", PowerShell.quote("C:\\a\u2019; calc \u2018b'.exe"))
        assertFailsWith<IllegalArgumentException> { PowerShell.quote("a\"b") }
        assertFailsWith<IllegalArgumentException> { PowerShell.quote("a\nb") }
    }

    /** Pede ao PowerShell só para analisar o script (nada é executado) e devolver os textos que entendeu. */
    @Test fun `script do firewall e analisado como um unico comando por regra`() {
        val path = "C:\\Jogos \$(calc) `n & %TEMP%\\it\u2019s 'x'; Remove-Item.exe"
        val f = tmp.newFile("s.txt").apply { writeText(WindowsFirewall.blockScript(path), Charsets.UTF_8) }
        val check = "\$e=\$null;\$a=[Management.Automation.Language.Parser]::ParseInput([IO.File]::ReadAllText('${f.path}'),[ref]\$null,[ref]\$e);" +
            "[Console]::OutputEncoding=[Text.Encoding]::UTF8;\$e.Count;\$a.FindAll({\$args[0] -is [Management.Automation.Language.CommandAst]},\$true)|%{\$_.GetCommandName()};" +
            "\$a.FindAll({\$args[0] -is [Management.Automation.Language.StringConstantExpressionAst]},\$true)|?{\$_.Value -like 'C:\\*'}|%{\$_.Value}"
        val out = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", check).redirectErrorStream(true).start()
            .inputStream.readBytes().toString(Charsets.UTF_8).trim().lines().map { it.trim() }
        assertEquals(listOf("0", "Remove-NetFirewallRule", "New-NetFirewallRule", "Out-Null", "New-NetFirewallRule", "Out-Null", path, path), out)
    }

    @Test fun `le regra de bloqueio do registro`() {
        val rule = "v2.33|Action=Block|Active=TRUE|Dir=Out|App=C:\\Apps\\Um App.exe|Name=Cerberus: bloquear|EmbedCtxt=Cerberus|"
        assertEquals("c:\\apps\\um app.exe", WindowsFirewall.blockedProgram(rule))
        assertNull(WindowsFirewall.blockedProgram(rule.replace("TRUE", "FALSE")))
        assertNull(WindowsFirewall.blockedProgram(rule.replace("Block", "Allow")))
        assertNull(WindowsFirewall.blockedProgram(rule.replace("Dir=Out", "Dir=In")))
        WindowsFirewall.status() // só leitura, sem administrador
    }

    @Test fun `lista conexoes reais com programa e destino`() {
        val now = Connections.current()
        println("programas conectados: ${now.size}")
        assertTrue(now.all { it.program.isAbsolute && it.connections > 0 && it.remotes.isNotEmpty() })
        assertTrue(now.none { t -> t.remotes.any { it == "127.0.0.1" || it == "0.0.0.0" } })
    }

    @Test fun `pasta de dados fica fora do C quando instalado em outro disco`() {
        fun choose(o: String?, i: String?) = AppDirs.choose(o, i?.let(::File), "C:", "C:\\U\\Local").path
        assertEquals("D:\\Programas\\Cerberus-dados", choose(null, "D:\\Programas\\Cerberus"))
        assertEquals("C:\\U\\Local\\Cerberus", choose(null, "C:\\Program Files\\Cerberus"))
        assertEquals("C:\\U\\Local\\Cerberus", choose(null, null))
        assertEquals("E:\\x", choose("E:\\x", "D:\\y"))
    }

    @Test fun `entende comandos de inicio automatico`() {
        val exe = tmp.newFile("Meu App.exe").apply { writeText("x") }
        val system = File(System.getenv("SystemRoot"), "System32\\rundll32.exe").path
        assertEquals(exe.path to "--min", StartupItems.split("\"${exe.path}\" --min"))
        assertEquals(exe.path to "/s \"a b\"", StartupItems.split("${exe.path} /s \"a b\""))
        assertEquals(exe.path to "", StartupItems.split(exe.path.removeSuffix(".exe")))
        assertEquals("inexistente.exe" to "/x", StartupItems.split("inexistente.exe /x"))
        for (c in listOf("rundll32 a.dll,B", "%windir%\\system32\\rundll32.exe a.dll,B", "\\SystemRoot\\System32\\rundll32.exe a.dll,B", "system32\\rundll32.exe a.dll,B"))
            assertEquals(system.lowercase() to "a.dll,B", StartupItems.split(c).let { it.first?.lowercase() to it.second })
        assertEquals(null to "", StartupItems.split("  "))
    }

    @Test fun `vigia entrega arquivo novo pronto e ignora download parcial e pasta excluida`() {
        val root = tmp.newFolder("dl")
        val skip = File(root, "dados").apply { mkdirs() }
        val got = LinkedBlockingQueue<File>()
        FolderWatcher(listOf(root), listOf(skip), got::add, {}, settleMillis = 300).use { w ->
            assertEquals(listOf(root), w.active)
            File(skip, "a.bin").writeText("x")
            val part = File(root, "jogo.zip.crdownload").apply { writeText("meio") }
            Thread.sleep(1200)
            assertTrue(got.isEmpty())
            part.renameTo(File(root, "jogo.zip"))
            assertEquals("jogo.zip", got.poll(5, TimeUnit.SECONDS)?.name)
            File(root, "sub/fundo").mkdirs()
            File(root, "sub/fundo/b.txt").writeText("x")
            assertEquals("b.txt", got.poll(5, TimeUnit.SECONDS)?.name)
        }
    }

    @Test fun `rajada de arquivos criptografados gera alerta`() {
        val root = tmp.newFolder("docs")
        val alerts = LinkedBlockingQueue<BurstAlert>()
        repeat(40) { File(root, "doc$it.txt").writeText("texto ".repeat(1000)) }
        FolderWatcher(listOf(root), emptyList(), {}, alerts::add, settleMillis = 300).use {
            repeat(40) { File(root, "doc$it.txt").writeBytes(Random(it).nextBytes(8000)) }
            assertNotNull(alerts.poll(10, TimeUnit.SECONDS))
        }
    }

    @Test fun `le a inicializacao real sem alterar nada`() {
        val start = System.currentTimeMillis()
        val items = StartupItems.load()
        println("inicializacao: " + StartupSource.entries.joinToString { s -> "$s=${items.count { it.source == s }}" } + " em ${System.currentTimeMillis() - start} ms, sem programa: ${items.count { !it.exists }}")
        assertTrue(items.any { it.source == StartupSource.SERVICE && it.exists })
        assertTrue(items.any { it.source == StartupSource.TASK })
        assertTrue(items.filter { it.switchable }.all { it.source == StartupSource.RUN || it.source == StartupSource.FOLDER })
        assertEquals(items.size, items.map { it.key }.distinct().size)
    }

    @Test fun `confere assinatura do windows, falta dela e adulteracao`() {
        val windows = File(System.getenv("SystemRoot"))
        val catalog = File(windows, "System32\\notepad.exe")
        val embedded = File(windows, "explorer.exe")
        val changed = tmp.newFile("d'água \u2019 mudado.exe").apply { writeBytes(embedded.readBytes().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }) }
        val plain = File(System.getProperty("cerberus.nativos"), "yara_x_capi.dll")
        val got = Signatures.of(listOf(catalog, embedded, changed, plain, File("C:\\nao\\existe.exe")))
        assertTrue(got.getValue(catalog).byMicrosoft)
        assertTrue(got.getValue(embedded).byMicrosoft)
        assertEquals(Trust.TAMPERED, got.getValue(changed).trust)
        assertFalse(got.getValue(changed).byMicrosoft)
        assertEquals(Trust.UNSIGNED, got.getValue(plain).trust)
        assertEquals(Trust.UNKNOWN, got.getValue(File("C:\\nao\\existe.exe")).trust)
    }

    @Test fun `marca de ligado e desligado igual a do gerenciador de tarefas`() {
        assertContentEquals(byteArrayOf(2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), StartupItems.mark(true, 0))
        // 1/1/1970 em intervalos de 100 ns desde 1601: 0x019DB1DED53E8000.
        assertEquals("03000000" + "00803ed5deb19d01", StartupItems.mark(false, 0).joinToString("") { "%02x".format(it) })
    }

    @Test fun `atualizacao instala na mesma pasta e o comando fica legivel`() {
        val command = WindowsUpdates.command(File("D:\\Meus Apps\\Cerberus-dados\\atualizacao\\c.msi"), File("D:\\Meus Apps\\Zé d'Água\\Cerberus.exe"), 42)
        val script = command.last()
        assertTrue("-EncodedCommand" !in command && "Wait-Process -Id 42 " in script)
        // O PowerShell só monta e mostra o pedido; nada é instalado.
        val dry = script.substringAfter("; ").substringBefore("; foreach") + "; \$b=[Text.Encoding]::UTF8.GetBytes(\$pedido); [Console]::OpenStandardOutput().Write(\$b,0,\$b.Length)"
        val out = ProcessBuilder(PowerShell.command(dry)).start().inputStream.readBytes().decodeToString()
        assertEquals("/i \"D:\\Meus Apps\\Cerberus-dados\\atualizacao\\c.msi\" /passive /norestart INSTALLDIR=\"D:\\Meus Apps\\Zé d'Água\"", out)
    }

    @Test fun `mexer numa isca avisa na hora e so uma vez`() {
        val root = tmp.newFolder("iscas")
        val other = File(root, "!cerberus-isca.docx").apply { writeText("arquivo do usuário com o mesmo nome") }
        val decoys = Decoys(listOf(root))
        val ready = decoys.plant()
        assertEquals(1, ready.size)
        assertEquals("arquivo do usuário com o mesmo nome", other.readText())
        val alerts = LinkedBlockingQueue<File>()
        val files = LinkedBlockingQueue<File>()
        FolderWatcher(listOf(root), emptyList(), files::add, {}, settleMillis = 200, decoys = decoys, onDecoy = alerts::add).use {
            Thread.sleep(300)
            assertTrue(alerts.isEmpty())
            // O Java não recria um arquivo oculto; quem sequestra arquivos escreve por cima, como aqui.
            java.io.RandomAccessFile(ready[0], "rw").use { it.write(Random(1).nextBytes(4000)) }
            assertEquals(ready[0].name, alerts.poll(5, TimeUnit.SECONDS)?.name)
            // O vigia pode estar lendo o arquivo neste instante.
            assertTrue((1..40).any { ready[0].delete() || run { Thread.sleep(50); false } })
            assertNull(alerts.poll(1, TimeUnit.SECONDS))
            assertTrue(files.none { it.name == ready[0].name })
        }
        decoys.plant()
        decoys.remove()
        assertFalse(ready[0].exists())
        assertTrue(other.exists(), "nunca apaga o que não criou")
    }

    @Test fun `apagar ou renomear uma isca tambem avisa`() {
        val root = tmp.newFolder("iscas2")
        val decoys = Decoys(listOf(root)).also { it.plant() }
        val alerts = LinkedBlockingQueue<File>()
        FolderWatcher(listOf(root), emptyList(), {}, {}, settleMillis = 200, decoys = decoys, onDecoy = alerts::add).use {
            decoys.files[0].renameTo(File(root, "a.trancado"))
            assertNotNull(alerts.poll(5, TimeUnit.SECONDS))
        }
    }

    @Test fun `analise agendada respeita o prazo`() {
        val day = 86_400_000L
        val now = 100 * day
        fun last(at: Long) = LastScan(at, 1, 0, 0, 1)
        assertFalse(Settings().scanIsDue(now))
        assertTrue(Settings(schedule = ScanSchedule.DAILY).scanIsDue(now))
        assertFalse(Settings(schedule = ScanSchedule.DAILY, lastScan = last(now - day / 2)).scanIsDue(now))
        assertTrue(Settings(schedule = ScanSchedule.DAILY, lastScan = last(now - day)).scanIsDue(now))
        assertFalse(Settings(schedule = ScanSchedule.WEEKLY, lastScan = last(now - 2 * day)).scanIsDue(now))
        assertFalse(Settings(schedule = ScanSchedule.DAILY, lastScan = last(0), lastScheduledScan = now - 1).scanIsDue(now))
    }

    @Test fun `numeros e datas saem em portugues sem depender do java instalado`() {
        assertEquals("5.089", Format.count(5089))
        assertEquals("1.234.567", Format.count(1_234_567))
        assertEquals("-1.000", Format.count(-1000))
        assertEquals("0", Format.count(0))
        assertEquals("75,3 MB", Format.size(78_954_928))
        assertEquals("100 MB", Format.size(104_857_600))
        assertEquals("1,0 KB", Format.size(1024))
        val zone = java.time.ZoneId.of("UTC")
        val now = java.time.Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()
        assertEquals("hoje às 09:05", Format.moment(java.time.Instant.parse("2026-12-22T09:05:00Z").toEpochMilli(), now, zone))
        assertEquals("ontem às 23:59", Format.moment(java.time.Instant.parse("2026-12-21T23:59:00Z").toEpochMilli(), now, zone))
        assertEquals("3 de mar. às 00:00", Format.moment(java.time.Instant.parse("2026-03-03T00:00:00Z").toEpochMilli(), now, zone))
        assertEquals("1 de jan. de 2025 às 10:00", Format.moment(java.time.Instant.parse("2025-01-01T10:00:00Z").toEpochMilli(), now, zone))
    }
}
