package it.esempio.lungolastrada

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
    val distance: Float,
    val lang: String,
) {
    val wikiUrl: String
        get() = "https://$lang.m.wikipedia.org/wiki/" +
            URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")
}

/**
 * Cerca su Wikipedia le voci geolocalizzate vicino a una posizione.
 * Una sola richiesta restituisce titolo, coordinate, descrizione breve e le prime frasi della voce.
 * Gratuito, senza chiave API.
 */
object WikiRepo {

    private const val USER_AGENT = "LungoLaStrada/1.0 (app Android personale)"

    fun nearby(lat: Double, lon: Double, radius: Int, lang: String): List<Poi> {
        val r = radius.coerceIn(10, 10000)
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&generator=geosearch&ggscoord=$lat%7C$lon&ggsradius=$r&ggslimit=20" +
            "&prop=coordinates%7Cdescription%7Cextracts" +
            "&exintro=1&explaintext=1&exsentences=3&exlimit=20"

        val json = JSONObject(httpGet(url))
        val pages = json.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()

        val out = ArrayList<Poi>()
        val dist = FloatArray(1)
        for (i in 0 until pages.length()) {
            val p = pages.getJSONObject(i)
            val coord = p.optJSONArray("coordinates")?.optJSONObject(0) ?: continue
            val pLat = coord.getDouble("lat")
            val pLon = coord.getDouble("lon")
            Location.distanceBetween(lat, lon, pLat, pLon, dist)
            out += Poi(
                id = p.getLong("pageid"),
                title = p.getString("title"),
                lat = pLat,
                lon = pLon,
                description = p.optString("description", ""),
                extract = p.optString("extract", ""),
                distance = dist[0],
                lang = lang,
            )
        }
        return out.filter { isInteresting(it) }.sortedBy { it.distance }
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

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
