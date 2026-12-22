package cerberus.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window
import java.io.File

/** Integrações pequenas com o Windows: barra de título, pastas conhecidas e início automático. */
object WindowsShell {
    @Suppress("FunctionName")
    private interface Dwm : StdCallLibrary {
        fun DwmSetWindowAttribute(window: Pointer, attribute: Int, value: IntByReference, size: Int): Int
    }

    private val dwm by lazy { runCatching { Native.load("dwmapi", Dwm::class.java) }.getOrNull() }

    /** Pinta a barra de título nativa com a cor do app (Windows 11; versões antigas ignoram). */
    fun paintTitleBar(window: Window, dark: Boolean, background: Int, text: Int) {
        val handle = Native.getWindowPointer(window) ?: return
        fun set(attribute: Int, value: Int) = dwm?.DwmSetWindowAttribute(handle, attribute, IntByReference(value), 4)
        fun bgr(rgb: Int) = ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF)
        set(20, if (dark) 1 else 0)
        set(35, bgr(background))
        set(36, bgr(text))
    }

    private fun known(id: com.sun.jna.platform.win32.Guid.GUID) = runCatching { File(Shell32Util.getKnownFolderPath(id)) }.getOrNull()

    val downloads: File? get() = known(KnownFolders.FOLDERID_Downloads)
    val desktop: File? get() = known(KnownFolders.FOLDERID_Desktop)
    val startup: List<File> get() = listOfNotNull(known(KnownFolders.FOLDERID_Startup), known(KnownFolders.FOLDERID_CommonStartup))

    /** Arquivos do Windows usados para recusar uma base que acusaria o próprio sistema. */
    fun cleanSamples(): List<File> {
        val win = File(System.getenv("SystemRoot") ?: return emptyList())
        return listOf("explorer.exe", "notepad.exe", "System32/kernel32.dll", "System32/cmd.exe", "System32/svchost.exe",
            "System32/ntdll.dll", "System32/user32.dll", "System32/taskhostw.exe", "System32/rundll32.exe", "System32/msiexec.exe")
            .map { File(win, it) }.filter { it.isFile }
    }

    private const val RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val VALUE = "Cerberus"

    var startsWithWindows: Boolean
        get() = runCatching { Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, VALUE) }.getOrDefault(false)
        set(on) {
            val exe = AppDirs.installedExe ?: return
            if (on) Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN, VALUE, "\"${exe.path}\" --bandeja")
            else if (startsWithWindows) Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN, VALUE)
        }
}
