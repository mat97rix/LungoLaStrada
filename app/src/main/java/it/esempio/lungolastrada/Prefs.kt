package it.esempio.lungolastrada

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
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

    val saved: List<Saved>
        get() {
            val arr = try { JSONArray(sp.getString("saved", "[]")) } catch (_: Exception) { JSONArray() }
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
        writeSaved(listOf(s) + list)
        return true
    }

    @Synchronized
    fun removeSaved(id: Long) = writeSaved(saved.filter { it.id != id })

    private fun writeSaved(list: List<Saved>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("lat", it.lat)
                .put("lon", it.lon).put("url", it.url).put("at", it.savedAt))
        }
        sp.edit().putString("saved", arr.toString()).apply()
    }
}
