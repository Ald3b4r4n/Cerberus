package cerberus.android.apps

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import cerberus.core.apps.AppProfile
import cerberus.core.apps.AppRisk
import cerberus.core.apps.RiskReport
import cerberus.core.scan.FileTarget
import cerberus.core.scan.Scanner
import cerberus.core.scan.Threat
import cerberus.core.scan.sha256
import cerberus.core.scan.toHex
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

data class InspectedApp(
    val packageName: String,
    val label: String,
    val system: Boolean,
    val usesInternet: Boolean,
    val source: String,
    val version: String,
    val updatedAt: Long,
    /** Identifica quem assinou: "confiar" vale só enquanto a assinatura for a mesma. */
    val signer: String,
    /** O mesmo certificado em SHA-1, que é como as listas de apps espiões o publicam. */
    val signerSha1: String,
    val report: RiskReport,
)

/** Lê o que o Android informa sobre cada app e aplica a análise de risco do núcleo. */
class AppInspector(private val context: Context) {
    private val pm = context.packageManager

    fun all(onProgress: (Int, Int) -> Unit = { _, _ -> }): List<InspectedApp> {
        // Só os nomes de uma vez: pedir todos os detalhes juntos estoura o limite da chamada ao sistema.
        val names = pm.getInstalledApplications(0).map { it.packageName }.filter { it != context.packageName }
        return names.mapIndexedNotNull { i, name -> one(name).also { onProgress(i + 1, names.size) } }
    }

    fun one(packageName: String): InspectedApp? = try {
        val info = pm.getPackageInfo(packageName, DETAILS)
        inspect(info, installer(packageName))
    } catch (e: PackageManager.NameNotFoundException) {
        null // removido no meio da análise
    }

    /** Avalia um APK que ainda não foi instalado. */
    fun archive(apk: File): InspectedApp? {
        val info = pm.getPackageArchiveInfo(apk.path, DETAILS) ?: return null
        info.applicationInfo?.apply { sourceDir = apk.path; publicSourceDir = apk.path }
        return inspect(info, null, installed = false)
    }

    /** Passa os arquivos do app pelos motores do núcleo. */
    fun scanFiles(packageName: String, scanner: Scanner): Threat? {
        val app = try {
            pm.getApplicationInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        return (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).firstNotNullOfOrNull { scanner.scan(FileTarget(File(it))).threat }
    }

    private fun inspect(info: PackageInfo, installer: String?, installed: Boolean = true): InspectedApp {
        val app = checkNotNull(info.applicationInfo)
        val system = installed && app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        val permissions = info.requestedPermissions.orEmpty().toSet()
        val certificate = certificate(info)
        val label = app.loadLabel(pm).toString()
        val profile = AppProfile(
            packageName = info.packageName,
            label = label,
            permissions = permissions,
            fromStore = installer in STORES,
            system = system,
            debugSigned = certificate?.subjectX500Principal?.name?.contains("CN=Android Debug") == true,
            debuggable = app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            targetSdk = app.targetSdkVersion,
            hasAccessibilityService = info.services.orEmpty().any { it.permission == Manifest.permission.BIND_ACCESSIBILITY_SERVICE },
            hasNotificationListener = info.services.orEmpty().any { it.permission == Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE },
            hasDeviceAdmin = info.receivers.orEmpty().any { it.permission == Manifest.permission.BIND_DEVICE_ADMIN },
            // Num APK ainda não instalado não dá para saber; não conta contra ele.
            hasLauncherIcon = !installed || pm.getLaunchIntentForPackage(info.packageName) != null,
        )
        return InspectedApp(
            packageName = info.packageName,
            label = label,
            system = system,
            usesInternet = Manifest.permission.INTERNET in permissions,
            source = when {
                !installed -> "Ainda não instalado"
                system -> "Veio com o aparelho"
                installer in STORES -> STORES.getValue(installer!!)
                else -> "Fora de uma loja"
            },
            version = info.versionName.orEmpty(),
            updatedAt = info.lastUpdateTime,
            signer = certificate?.encoded?.inputStream()?.sha256()?.toHex().orEmpty(),
            signerSha1 = certificate?.let { MessageDigest.getInstance("SHA-1").digest(it.encoded).toHex() }.orEmpty(),
            report = AppRisk.evaluate(profile),
        )
    }

    private fun certificate(info: PackageInfo): X509Certificate? {
        val bytes = info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray() ?: return null
        return runCatching { CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()) as X509Certificate }.getOrNull()
    }

    private fun installer(packageName: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(packageName).installingPackageName
        else @Suppress("DEPRECATION") pm.getInstallerPackageName(packageName)
    }.getOrNull()

    private companion object {
        const val DETAILS = PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.MATCH_DISABLED_COMPONENTS
        val STORES = mapOf(
            "com.android.vending" to "Google Play",
            "com.sec.android.app.samsungapps" to "Galaxy Store",
            "com.amazon.venezia" to "Amazon Appstore",
            "com.huawei.appmarket" to "AppGallery",
            "com.xiaomi.mipicks" to "GetApps",
            "org.fdroid.fdroid" to "F-Droid",
        )
    }
}
