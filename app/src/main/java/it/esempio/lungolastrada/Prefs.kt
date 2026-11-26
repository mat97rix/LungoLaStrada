package it.esempio.lungolastrada

import android.content.Context
import java.util.Locale

/** Impostazioni salvate sul telefono. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("impostazioni", Context.MODE_PRIVATE)

    /** Raggio in metri entro cui un punto di interesse viene segnalato. */
    var radius: Int
        get() = sp.getInt("radius", 400)
        set(v) = sp.edit().putInt("radius", v).apply()

    /** Avvia/ferma automaticamente quando Google Maps inizia/finisce una navigazione. */
    var autoWithMaps: Boolean
        get() = sp.getBoolean("autoWithMaps", true)
        set(v) = sp.edit().putBoolean("autoWithMaps", v).apply()

    /** Lingua di Wikipedia (it, en, fr...). */
    var lang: String
        get() = sp.getString("lang", null) ?: Locale.getDefault().language.ifBlank { "it" }
        set(v) = sp.edit().putString("lang", v).apply()
}
