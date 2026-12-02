package it.esempio.lungolastrada

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Impostazioni salvate sul telefono. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("impostazioni", Context.MODE_PRIVATE)

    /** L'introduzione del primo avvio è stata vista. */
    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit().putBoolean("onboarded", v).apply()

    /** Raggio in metri entro cui un punto di interesse viene segnalato. */
    var radius: Int
        get() = sp.getInt("radius", 400)
        set(v) = sp.edit().putInt("radius", v).apply()

    /** (Avanzato) Avvia/ferma automaticamente quando Google Maps inizia/finisce una navigazione. */
    var autoWithMaps: Boolean
        get() = sp.getBoolean("autoWithMaps", false)
        set(v) = sp.edit().putBoolean("autoWithMaps", v).apply()

    /** Modalità scelta a mano; null = automatica (in base alla velocità). */
    var modePref: Mode?
        get() = sp.getString("modePref", null)?.let { n -> Mode.entries.firstOrNull { it.name == n } }
        set(v) = sp.edit().putString("modePref", v?.name).apply()

    /** Avvio automatico quando Android riconosce che sei su un veicolo (anche da passeggero). */
    var autoVehicle: Boolean
        get() = sp.getBoolean("autoVehicle", false)
        set(v) = sp.edit().putBoolean("autoVehicle", v).apply()

    /** Bluetooth dell'auto: quando il telefono si collega, l'app parte da sola. */
    var carBtAddress: String?
        get() = sp.getString("carBtAddress", null)
        set(v) = sp.edit().putString("carBtAddress", v).apply()

    var carBtName: String?
        get() = sp.getString("carBtName", null)
        set(v) = sp.edit().putString("carBtName", v).apply()

    /** Lingua di Wikipedia e della voce (it, en, fr...). */
    var lang: String
        get() = sp.getString("lang", null) ?: Locale.getDefault().language.ifBlank { "it" }
        set(v) = sp.edit().putString("lang", v).apply()

    /** Legge ad alta voce ogni nuovo punto di interesse. */
    var voiceAuto: Boolean
        get() = sp.getBoolean("voiceAuto", true)
        set(v) = sp.edit().putBoolean("voiceAuto", v).apply()

    /** Nome della voce scelta (null = la migliore disponibile). */
    var voiceName: String?
        get() = sp.getString("voiceName", null)
        set(v) = sp.edit().putString("voiceName", v).apply()

    /** Velocità di lettura: 1.0 = normale. */
    var speechRate: Float
        get() = sp.getFloat("speechRate", 1.0f)
        set(v) = sp.edit().putFloat("speechRate", v).apply()

    /** Categorie da segnalare. */
    var categories: Set<Category>
        get() {
            val names = sp.getStringSet("cats", null) ?: return Category.entries.toSet()
            return Category.entries.filter { it.name in names }.toSet()
        }
        set(v) = sp.edit().putStringSet("cats", v.map { it.name }.toSet()).apply()

    // ---------- Luoghi salvati ----------

    data class Saved(val id: Long, val title: String, val lat: Double, val lon: Double, val url: String, val savedAt: Long)

    val saved: List<Saved> get() = readList("saved")

    /** Ultimi posti segnalati (diario di viaggio), dal più recente. */
    val history: List<Saved> get() = readList("history")

    @Synchronized
    fun addHistory(s: Saved) = writeList("history", (listOf(s) + history.filter { it.id != s.id }).take(100))

    @Synchronized
    fun clearHistory() = writeList("history", emptyList())

    private fun readList(key: String): List<Saved> {
            val arr = try { JSONArray(sp.getString(key, "[]")) } catch (_: Exception) { JSONArray() }
            return (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Saved(o.getLong("id"), o.getString("title"), o.getDouble("lat"), o.getDouble("lon"),
                    o.optString("url"), o.optLong("at"))
            }
        }

    @Synchronized
    fun addSaved(s: Saved): Boolean {
        val list = saved
        if (list.any { it.id == s.id }) return false
        writeList("saved", listOf(s) + list)
        return true
    }

    @Synchronized
    fun removeSaved(id: Long) = writeList("saved", saved.filter { it.id != id })

    private fun writeList(key: String, list: List<Saved>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("lat", it.lat)
                .put("lon", it.lon).put("url", it.url).put("at", it.savedAt))
        }
        sp.edit().putString(key, arr.toString()).apply()
    }
}
