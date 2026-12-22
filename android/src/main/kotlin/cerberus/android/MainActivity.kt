package cerberus.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import cerberus.android.ui.AndroidShell
import cerberus.android.ui.Tab
import cerberus.ui.theme.CerberusTheme

class MainActivity : ComponentActivity() {
    private var tab by mutableStateOf(Tab.GUARD)
    private var openedApp by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.auto(0, 0), SystemBarStyle.auto(0, 0))
        // A barra de abas já dá contraste aos botões do sistema.
        window.isNavigationBarContrastEnforced = false
        savedInstanceState?.getString(EXTRA_TAB)?.let { tab = Tab.valueOf(it) } ?: handle(intent)
        val app = application as CerberusApp
        app.resumeServices()
        app.checkUpdatesOnOpen()
        setContent {
            CerberusTheme(isSystemInDarkTheme()) {
                AndroidShell(app, tab, { tab = it }, openedApp, { openedApp = it })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // Apps podem ter sido instalados ou removidos enquanto o Cerberus estava fora da tela.
        (application as CerberusApp).analyzeApps(deep = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_TAB, tab.name)
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> check(listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)))
            Intent.ACTION_SEND_MULTIPLE -> check(IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty())
            else -> {
                intent.getStringExtra(EXTRA_TAB)?.let { name -> Tab.entries.firstOrNull { it.name == name } }?.let { tab = it }
                openedApp = intent.getStringExtra(EXTRA_APP)
            }
        }
    }

    private fun check(uris: List<Uri>) {
        // Só conteúdo entregue por outro app; um caminho file:// poderia apontar para dados do próprio Cerberus.
        val safe = uris.filter { it.scheme == "content" }
        if (safe.isEmpty()) return
        tab = Tab.FILES
        (application as CerberusApp).checkFiles(safe)
    }

    companion object {
        const val EXTRA_TAB = "aba"
        const val EXTRA_APP = "app"
    }
}
