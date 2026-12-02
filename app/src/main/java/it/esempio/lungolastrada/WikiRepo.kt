package it.esempio.lungolastrada

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import org.json.JSONObject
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

/**
 * Cerca su Wikipedia le voci geolocalizzate vicino a una posizione.
 * Una sola richiesta restituisce titolo, coordinate, descrizione, foto e le prime frasi della voce.
 * Gratuito, senza chiave API.
 */
object WikiRepo {

    private const val USER_AGENT = "PointOfInterest/1.3 (https://github.com/mat97rix/LungoLaStrada)"

    fun nearby(lat: Double, lon: Double, radius: Int, lang: String, categories: Set<Category>): List<Poi> {
        val r = radius.coerceIn(10, 10000)
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&generator=geosearch&ggscoord=$lat%7C$lon&ggsradius=$r&ggslimit=20" +
            "&prop=coordinates%7Cdescription%7Cextracts%7Cpageimages%7Cinfo" +
            "&exintro=1&explaintext=1&exsentences=3&exlimit=20" +
            "&piprop=thumbnail&pithumbsize=256&pilimit=20"

        val json = JSONObject(String(httpGet(url)))
        val pages = json.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()

        val out = ArrayList<Poi>()
        val dist = FloatArray(1)
        for (i in 0 until pages.length()) {
            val p = pages.getJSONObject(i)
            val coord = p.optJSONArray("coordinates")?.optJSONObject(0) ?: continue
            val pLat = coord.getDouble("lat")
            val pLon = coord.getDouble("lon")
            Location.distanceBetween(lat, lon, pLat, pLon, dist)
            val title = p.getString("title")
            val desc = p.optString("description", "")
            out += Poi(
                id = p.getLong("pageid"),
                title = title,
                lat = pLat,
                lon = pLon,
                description = desc,
                extract = p.optString("extract", ""),
                thumbUrl = p.optJSONObject("thumbnail")?.optString("source")?.ifBlank { null },
                category = Category.of(title, desc),
                articleLength = p.optInt("length", 0),
                distance = dist[0],
                lang = lang,
            )
        }
        return out.filter { isInteresting(it) && it.category in categories }.sortedBy { it.distance }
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

    private fun httpGet(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
