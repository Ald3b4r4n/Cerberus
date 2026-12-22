package cerberus.android.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import cerberus.android.BuildConfig
import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import cerberus.core.update.ReleaseAsset
import cerberus.core.update.ReleaseInfo
import cerberus.core.update.UpdatePlatform
import java.io.File
import java.io.IOException

/** Atualiza o próprio Cerberus. Além do SHA-256, exige o mesmo app e a mesma assinatura. */
class AndroidUpdates(private val context: Context) : UpdatePlatform {
    private val pm = context.packageManager
    override val version: String = BuildConfig.VERSION_NAME
    override val folder: File get() = File(context.cacheDir, "atualizacao").apply { mkdirs() }

    override fun pick(release: ReleaseInfo): ReleaseAsset? = release.asset { it.endsWith("-android.apk") }

    override fun verify(file: File) {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val next = pm.getPackageArchiveInfo(file.path, flags) ?: throw IOException("O arquivo baixado não é um APK válido")
        val current = pm.getPackageInfo(context.packageName, flags)
        if (next.packageName != current.packageName) throw IOException("O APK baixado é de outro app")
        if (next.longVersionCode <= current.longVersionCode) throw IOException("O APK baixado não é mais novo que o instalado")
        val expected = signers(current)
        if (expected.isEmpty() || signers(next) != expected) throw IOException("O APK baixado foi assinado por outra pessoa; atualização recusada")
    }

    private fun signers(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map { it.toByteArray().inputStream().sha256().toHex() }.toSet()

    override fun canInstall(): Boolean = pm.canRequestPackageInstalls()

    override fun askPermission() = context.startActivity(
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    override fun install(file: File) = context.startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.arquivos", file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
