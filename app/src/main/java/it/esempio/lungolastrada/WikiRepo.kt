package it.esempio.lungolastrada

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Poi(
    val id: Long,
    val title: String,
    val lat: Double,
    val lon: Double,
    val description: String,
    val extract: String,
    val thumbUrl: String?,
    val category: Category,
    /** Lunghezza della voce in byte: più è lunga, più il posto è notevole. */
    val articleLength: Int,
    val distance: Float,
    val lang: String,
) {
    val wikiUrl: String
        get() = "https://$lang.m.wikipedia.org/wiki/" +
            URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")
}

/** Rende i testi di Wikipedia adatti a essere ascoltati. */
object CleanText {
    private val parens = Regex("\\s*\\([^()]*\\)")
    private val brackets = Regex("\\s*\\[[^\\[\\]]*]")
    private val spaces = Regex("\\s{2,}")

    fun of(raw: String): String {
        var t = raw
        // Toglie le parentesi (date, pronuncia, nomi in altre lingue), anche annidate.
        repeat(3) { t = t.replace(parens, "") }
        t = t.replace(brackets, "")
        t = t.replace(spaces, " ").replace(" ,", ",").replace(" .", ".").trim()
        return t
    }

    /** Le prime [n] frasi, al massimo [maxChars] caratteri. */
    fun sentences(text: String, n: Int, maxChars: Int): String {
        val list = text.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        val out = StringBuilder()
        for (s in list.take(n)) {
            if (out.isNotEmpty() && out.length + s.length > maxChars) break
            if (out.isNotEmpty()) out.append(' ')
            out.append(s)
        }
        return if (out.length > maxChars) out.take(maxChars).toString() else out.toString()
    }
}

/**
 * Cerca su Wikipedia le voci geolocalizzate vicino a una posizione.
 * Una sola richiesta restituisce titolo, coordinate, descrizione, foto e le prime frasi della voce.
 * Gratuito, senza chiave API. Se non c'è rete usa le zone scaricate per l'uso offline.
 */
object WikiRepo {

    private const val USER_AGENT = "PointOfInterest/1.4 (https://github.com/mat97rix/LungoLaStrada)"
    private const val PROPS = "&prop=coordinates%7Cdescription%7Cextracts%7Cpageimages%7Cinfo" +
        "&exintro=1&explaintext=1&exsentences=3&exlimit=20" +
        "&piprop=thumbnail&pithumbsize=256&pilimit=20"

    fun nearby(ctx: Context, lat: Double, lon: Double, radius: Int, lang: String, categories: Set<Category>): List<Poi> {
        val all = try {
            val r = radius.coerceIn(10, 10000)
            val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
                "&generator=geosearch&ggscoord=$lat%7C$lon&ggsradius=$r&ggslimit=20$PROPS"
            parsePages(JSONObject(String(httpGet(url))), lang)
        } catch (e: Exception) {
            // Niente rete: proviamo con le zone scaricate.
            Offline.load(ctx, lang).ifEmpty { throw e }
        }
        val dist = FloatArray(1)
        return all.map { p ->
            Location.distanceBetween(lat, lon, p.lat, p.lon, dist)
            p.copy(distance = dist[0])
        }.filter { it.distance <= radius && isInteresting(it) && it.category in categories }
            .sortedBy { it.distance }
    }

    /** L'introduzione completa della voce, per il pulsante "Di più". */
    fun fullIntro(title: String, lang: String): String? = try {
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&prop=extracts&exintro=1&explaintext=1&redirects=1&titles=" + URLEncoder.encode(title, "UTF-8")
        val page = JSONObject(String(httpGet(url))).optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0)
        page?.optString("extract")?.let { CleanText.of(it) }?.ifBlank { null }
    } catch (_: Exception) {
        null
    }

    /** Scarica la foto della voce (piccola). Restituisce null se non c'è o se fallisce. */
    fun thumbnail(url: String?): Bitmap? {
        if (url == null) return null
        return try {
            val bytes = httpGet(url)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    internal fun parsePages(json: JSONObject, lang: String): List<Poi> {
        val pages = json.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        val out = ArrayList<Poi>()
        for (i in 0 until pages.length()) {
            val p = pages.getJSONObject(i)
            val coord = p.optJSONArray("coordinates")?.optJSONObject(0) ?: continue
            val title = p.getString("title")
            val desc = p.optString("description", "")
            out += Poi(
                id = p.getLong("pageid"),
                title = title,
                lat = coord.getDouble("lat"),
                lon = coord.getDouble("lon"),
                description = desc,
                extract = CleanText.of(p.optString("extract", "")),
                thumbUrl = p.optJSONObject("thumbnail")?.optString("source")?.ifBlank { null },
                category = Category.of(title, desc),
                articleLength = p.optInt("length", 0),
                distance = 0f,
                lang = lang,
            )
        }
        return out
    }

    /** Scarta voci poco "turistiche": strade, stazioni, comuni, quartieri... */
    private val skipTitlePrefixes = listOf(
        "via ", "viale ", "corso ", "strada ", "autostrada", "tangenziale", "raccordo",
        "stazione di ", "stazione ", "fermata ", "linea ", "svincolo", "uscita ",
        "street", "road ", "station",
    )
    private val skipDescriptionWords = listOf(
        "comune italiano", "frazione", "quartiere", "stazione ferroviaria", "fermata",
        "strada", "autostrada", "linea ferroviaria", "località", "zona urbanistica",
        "municipality", "railway station", "road in", "street in", "neighborhood",
    )

    private fun isInteresting(p: Poi): Boolean {
        if (p.extract.isBlank()) return false
        val t = p.title.lowercase()
        val d = p.description.lowercase()
        if (skipTitlePrefixes.any { t.startsWith(it) }) return false
        if (skipDescriptionWords.any { d.contains(it) }) return false
        return true
    }

    internal fun httpGet(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    // ---------- Uso offline ----------

    /** Zone scaricate: un file JSON per zona, nella memoria privata dell'app. */
    object Offline {
        data class Area(val file: File, val name: String, val count: Int, val lang: String)

        private fun dir(ctx: Context) = File(ctx.filesDir, "offline").apply { mkdirs() }

        fun areas(ctx: Context): List<Area> = dir(ctx).listFiles()?.mapNotNull { f ->
            try {
                val o = JSONObject(f.readText())
                Area(f, o.optString("name"), o.optJSONArray("pois")?.length() ?: 0, o.optString("lang"))
            } catch (_: Exception) { null }
        }?.sortedBy { it.name } ?: emptyList()

        fun delete(area: Area) { area.file.delete() }

        /** Tutti i punti scaricati in quella lingua. */
        fun load(ctx: Context, lang: String): List<Poi> = areas(ctx).filter { it.lang == lang }.flatMap { a ->
            try {
                val arr = JSONObject(a.file.readText()).getJSONArray("pois")
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val title = o.getString("title")
                    val desc = o.optString("description")
                    Poi(o.getLong("id"), title, o.getDouble("lat"), o.getDouble("lon"), desc,
                        o.optString("extract"), null, Category.of(title, desc), o.optInt("length"), 0f, lang)
                }
            } catch (_: Exception) { emptyList() }
        }

        /**
         * Scarica tutte le voci geolocalizzate entro 10 km. Chiamare fuori dal thread principale.
         * [progress] riceve (fatti, totale).
         */
        fun download(ctx: Context, lat: Double, lon: Double, lang: String, name: String,
                     progress: (Int, Int) -> Unit): Int {
            val listUrl = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
                "&list=geosearch&gscoord=$lat%7C$lon&gsradius=10000&gslimit=500"
            val geo = JSONObject(String(httpGet(listUrl))).optJSONObject("query")?.optJSONArray("geosearch") ?: JSONArray()
            val ids = (0 until geo.length()).map { geo.getJSONObject(it).getLong("pageid") }
            val pois = ArrayList<Poi>()
            ids.chunked(20).forEachIndexed { i, chunk ->
                val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
                    "&pageids=" + chunk.joinToString("%7C") + PROPS
                pois += parsePages(JSONObject(String(httpGet(url))), lang)
                progress(minOf((i + 1) * 20, ids.size), ids.size)
            }
            val arr = JSONArray()
            pois.forEach { p ->
                arr.put(JSONObject().put("id", p.id).put("title", p.title).put("lat", p.lat).put("lon", p.lon)
                    .put("description", p.description).put("extract", p.extract).put("length", p.articleLength))
            }
            val file = File(dir(ctx), "${lang}_${"%.2f".format(java.util.Locale.US, lat)}_${"%.2f".format(java.util.Locale.US, lon)}.json")
            file.writeText(JSONObject().put("name", name).put("lang", lang).put("pois", arr).toString())
            return pois.size
        }
    }
}
