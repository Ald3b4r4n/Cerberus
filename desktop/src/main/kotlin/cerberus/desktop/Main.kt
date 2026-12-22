package cerberus.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.Alignment
import cerberus.desktop.ui.AppShell
import cerberus.desktop.ui.Screen
import cerberus.ui.theme.Cerberus
import cerberus.ui.theme.CerberusTheme
import java.awt.Dimension
import java.io.File
import java.io.RandomAccessFile
import kotlin.system.exitProcess
import kotlinx.coroutines.delay

fun main(args: Array<String>) {
    val dirs = AppDirs.resolve()
    // O JNA extrai a própria DLL na primeira carga: que seja na pasta de dados, não no TEMP do sistema.
    System.setProperty("jna.tmpdir", File(dirs.root, "jna").apply { mkdirs() }.path)

    // Uma cópia por vez: a segunda só pede para a primeira aparecer.
    val showRequest = File(dirs.root, "mostrar")
    val lock = RandomAccessFile(File(dirs.root, "aberto"), "rw").channel.tryLock()
    if (lock == null) {
        showRequest.createNewFile()
        exitProcess(0)
    }
    showRequest.delete()

    val controller = Controller(dirs)
    Runtime.getRuntime().addShutdownHook(Thread(controller::close))
    val startHidden = "--bandeja" in args
    val initialScreen = args.firstOrNull { it.startsWith("--tela=") }?.substringAfter('=')?.let { n -> Screen.entries.firstOrNull { it.name.equals(n, true) } } ?: Screen.GUARD

    application {
        val settings by controller.settings.collectAsState()
        val dark = when (settings.theme) {
            ThemeChoice.SYSTEM -> isSystemInDarkTheme()
            ThemeChoice.DARK -> true
            ThemeChoice.LIGHT -> false
        }
        var visible by remember { mutableStateOf(!startHidden) }
        var screen by remember { mutableStateOf(initialScreen) }
        val trayState = rememberTrayState()
        val icon = remember { image("janela") }

        fun quit() {
            controller.close()
            exitApplication()
        }

        LaunchedEffect(Unit) {
            controller.alerts.collect { trayState.sendNotification(Notification(it.title, it.text, if (it.urgent) Notification.Type.Warning else Notification.Type.Info)) }
        }
        LaunchedEffect(Unit) { controller.quitRequests.collect { quit() } }
        LaunchedEffect(Unit) {
            while (true) {
                delay(700)
                if (showRequest.delete()) visible = true
            }
        }

        Tray(remember { image("bandeja") }, trayState, "Cerberus", onAction = { visible = true }) {
            Item("Abrir o Cerberus", onClick = { visible = true })
            Item("Análise rápida", onClick = { screen = Screen.SCAN; visible = true; controller.startScan(ScanKind.QUICK) })
            Separator()
            Item("Sair", onClick = ::quit)
        }

        val state = remember { WindowState(size = DpSize(1180.dp, 800.dp), position = WindowPosition(Alignment.Center)) }
        Window(
            onCloseRequest = { if (settings.closeToTray) visible = false else quit() },
            state = state, visible = visible, title = "Cerberus", icon = icon,
        ) {
            CerberusTheme(dark) {
                val c = Cerberus.colors
                LaunchedEffect(dark, visible) {
                    window.minimumSize = Dimension(980, 640)
                    window.background = java.awt.Color(c.background.toArgb())
                    WindowsShell.paintTitleBar(window, dark, c.background.toArgb() and 0xFFFFFF, c.text.toArgb() and 0xFFFFFF)
                }
                AppShell(controller, screen) { screen = it }
            }
        }
    }
    exitProcess(0)
}

private fun image(name: String) = BitmapPainter(
    loadImageBitmap(checkNotNull(Thread.currentThread().contextClassLoader.getResourceAsStream("icones/$name.png"))),
)
