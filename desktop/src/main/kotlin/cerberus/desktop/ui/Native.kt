package cerberus.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.ptr.PointerByReference
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.swing.filechooser.FileSystemView
import kotlin.concurrent.thread

object ProgramIcons {
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun of(program: File): ImageBitmap? = cache[program.path] ?: runCatching {
        val icon = FileSystemView.getFileSystemView().getSystemIcon(program, 32, 32) ?: return null
        val image = BufferedImage(icon.iconWidth, icon.iconHeight, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().run { icon.paintIcon(null, this, 0, 0); dispose() }
        image.toComposeImageBitmap().also { cache[program.path] = it }
    }.getOrNull()
}

object NativeDialogs {
    private val CLSID_DIALOG = Guid.CLSID("{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}")
    private val IID_DIALOG = Guid.IID("{D57C7288-D4AD-4768-BE02-9D969532D960}")
    private const val PICK_FOLDERS = 0x20
    private const val FILE_SYSTEM_ONLY = 0x40
    private const val FILE_SYSTEM_PATH = 0x80058000.toInt()

    /** Interface COM chamada pela posição do método na tabela virtual. */
    private class Com(pointer: Pointer) : Unknown(pointer) {
        fun call(index: Int, vararg args: Any?): Int = _invokeNativeInt(index, arrayOf(pointer, *args))
    }

    /** Seletor de pasta do próprio Windows. Bloqueia: chamar fora da thread da tela. `null` = cancelado. */
    fun pickFolder(title: String): File? {
        val owner = User32.INSTANCE.GetForegroundWindow()
        var picked: File? = null
        // O diálogo exige uma thread própria no modo "apartment".
        thread(name = "cerberus-dialogo") {
            Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED)
            try {
                val ref = PointerByReference()
                if (Ole32.INSTANCE.CoCreateInstance(CLSID_DIALOG, null, WTypes.CLSCTX_INPROC_SERVER, IID_DIALOG, ref).toInt() != 0) return@thread
                val dialog = Com(ref.value)
                try {
                    dialog.call(9, PICK_FOLDERS or FILE_SYSTEM_ONLY) // SetOptions
                    dialog.call(17, WString(title)) // SetTitle
                    if (dialog.call(3, owner) != 0) return@thread // Show
                    val itemRef = PointerByReference()
                    if (dialog.call(20, itemRef) != 0) return@thread // GetResult
                    val item = Com(itemRef.value)
                    try {
                        val name = PointerByReference()
                        if (item.call(5, FILE_SYSTEM_PATH, name) == 0) { // GetDisplayName
                            picked = File(name.value.getWideString(0)).takeIf { it.isDirectory }
                            Ole32.INSTANCE.CoTaskMemFree(name.value)
                        }
                    } finally {
                        item.Release()
                    }
                } finally {
                    dialog.Release()
                }
            } finally {
                Ole32.INSTANCE.CoUninitialize()
            }
        }.join()
        return picked
    }
}
