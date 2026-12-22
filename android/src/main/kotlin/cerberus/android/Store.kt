package cerberus.android

import android.content.Context
import androidx.core.content.edit

/** Preferências guardadas só neste aparelho. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("cerberus", Context.MODE_PRIVATE)

    var blocked: Set<String>
        get() = prefs.getStringSet("bloqueados", null).orEmpty().toSet()
        set(v) = prefs.edit { putStringSet("bloqueados", v) }

    /** "pacote|assinatura" dos apps em que o usuário confia. */
    var trusted: Set<String>
        get() = prefs.getStringSet("confiaveis", null).orEmpty().toSet()
        set(v) = prefs.edit { putStringSet("confiaveis", v) }

    var checkUpdates: Boolean
        get() = prefs.getBoolean("procurar-versao", true)
        set(v) = prefs.edit { putBoolean("procurar-versao", v) }

    var baseCheckedAt: Long
        get() = prefs.getLong("base-conferida", 0)
        set(v) = prefs.edit { putLong("base-conferida", v) }

    var guardOn: Boolean
        get() = prefs.getBoolean("vigia", false)
        set(v) = prefs.edit { putBoolean("vigia", v) }

    var firewallOn: Boolean
        get() = prefs.getBoolean("firewall", false)
        set(v) = prefs.edit { putBoolean("firewall", v) }
}
