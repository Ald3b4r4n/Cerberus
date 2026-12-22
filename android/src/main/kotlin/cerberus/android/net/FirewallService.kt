package cerberus.android.net

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import cerberus.android.CerberusApp
import cerberus.android.MainActivity
import cerberus.android.R
import cerberus.ui.Format

/**
 * Corta a internet dos apps escolhidos com uma VPN local: só eles entram no túnel, e nada do que
 * entra é lido ou enviado. O tráfego dos demais apps nem passa por aqui.
 */
class FirewallService : VpnService() {
    private val app get() = application as CerberusApp
    private var tunnel: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // O sistema exige a notificação logo no início, mesmo que o serviço vá parar em seguida.
        ServiceCompat.startForeground(
            this, NOTIFICATION, notification(app.blocked.value.size),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0,
        )
        if (intent?.action == STOP || !apply()) {
            shutDown()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun apply(): Boolean {
        if (prepare(this) != null) return false // o usuário ainda não autorizou, ou outra VPN assumiu
        val builder = Builder()
            .setSession("Cerberus")
            .addAddress("10.215.173.1", 32).addRoute("0.0.0.0", 0)
            .addAddress("fd00:ce7b:e705::1", 128).addRoute("::", 0)
            .setMetered(false)
            .setConfigureIntent(openApp())
        var count = 0
        for (name in app.blocked.value) {
            try {
                builder.addAllowedApplication(name)
                count++
            } catch (e: PackageManager.NameNotFoundException) {
                // app removido
            }
        }
        // Sem nenhum app na lista, o Android colocaria TODOS no túnel e o aparelho ficaria sem internet.
        if (count == 0) return false
        val next = try {
            builder.establish()
        } catch (e: IllegalStateException) {
            null
        } catch (e: SecurityException) {
            null
        } ?: return false
        tunnel?.close()
        tunnel = next
        app.firewallRunning.value = true
        return true
    }

    private fun shutDown() {
        tunnel?.close()
        tunnel = null
        app.firewallRunning.value = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Outra VPN assumiu ou o usuário desligou nas configurações do Android. */
    override fun onRevoke() = shutDown()

    override fun onDestroy() {
        tunnel?.close()
        tunnel = null
        app.firewallRunning.value = false
        super.onDestroy()
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 1, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "NETWORK"),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notification(count: Int): Notification = NotificationCompat.Builder(this, CerberusApp.CHANNEL_SERVICE)
        .setSmallIcon(R.drawable.ic_notificacao)
        .setContentTitle("Firewall ligado")
        .setContentText(Format.plural(count, "app sem internet", "apps sem internet"))
        .setContentIntent(openApp())
        .setOngoing(true).setShowWhen(false).build()

    companion object {
        const val APPLY = "cerberus.APLICAR"
        const val STOP = "cerberus.PARAR"
        private const val NOTIFICATION = 2
    }
}
