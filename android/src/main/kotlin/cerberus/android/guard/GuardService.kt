package cerberus.android.guard

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cerberus.android.CerberusApp
import cerberus.android.MainActivity
import cerberus.android.R
import cerberus.core.apps.RiskLevel
import cerberus.core.scan.Verdict
import kotlinx.coroutines.launch

/**
 * Analisa cada app logo depois de instalado ou atualizado.
 *
 * O Android 8 ou mais novo não entrega PACKAGE_ADDED a receptores do manifesto; por isso o
 * registro é feito aqui, dentro de um serviço que fica ligado.
 */
class GuardService : Service() {
    private val app get() = application as CerberusApp

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val name = intent.data?.schemeSpecificPart ?: return
            if (name == packageName) return
            // Numa atualização chegam os três avisos; só o último, PACKAGE_REPLACED, interessa.
            val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
            when (intent.action) {
                Intent.ACTION_PACKAGE_ADDED -> if (!replacing) inspect(name)
                Intent.ACTION_PACKAGE_REPLACED -> inspect(name)
                Intent.ACTION_PACKAGE_REMOVED -> if (!replacing) app.forget(name)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        // Transmissões do próprio sistema chegam mesmo com o receptor fechado a outros apps.
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, CerberusApp.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle("Vigiando novos apps")
            .setContentText("Cada instalação é analisada na hora")
            .setContentIntent(open("GUARD", 3))
            .setOngoing(true).setShowWhen(false).build()
        ServiceCompat.startForeground(this, 1, notification, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        app.guardRunning.value = true
        return START_STICKY
    }

    private fun inspect(name: String) {
        app.scope.launch {
            val found = app.inspector.one(name) ?: return@launch
            val threat = app.examine(found)
            app.put(found, threat)
            if ((found.report.level != RiskLevel.HIGH && threat == null) || app.isTrusted(found)) return@launch
            val alert = NotificationCompat.Builder(this@GuardService, CerberusApp.CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_notificacao)
                .setColor(0xFFC2263C.toInt())
                .setContentTitle(if (threat?.verdict == Verdict.MALICIOUS) "${found.label} é uma ameaça" else "${found.label} pede cuidado")
                .setContentText(threat?.name ?: found.report.reasons.first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(threat?.name ?: found.report.reasons.joinToString("\n")))
                .setContentIntent(open("APPS", name.hashCode(), name))
                .setAutoCancel(true).build()
            try {
                NotificationManagerCompat.from(this@GuardService).notify(name, 10, alert)
            } catch (e: SecurityException) {
                // Notificações desligadas: o aviso continua visível dentro do app.
            }
        }
    }

    private fun open(tab: String, request: Int, packageName: String? = null) = PendingIntent.getActivity(
        this, request, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, tab).putExtra(MainActivity.EXTRA_APP, packageName),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    override fun onDestroy() {
        unregisterReceiver(receiver)
        app.guardRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** Religa a vigilância e o firewall depois de reiniciar ou atualizar o app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            (context.applicationContext as CerberusApp).resumeServices()
        }
    }
}
