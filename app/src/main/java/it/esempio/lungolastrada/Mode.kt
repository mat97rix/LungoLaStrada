package it.esempio.lungolastrada

import android.location.Location

/**
 * Come ti stai muovendo. Ogni modalità ha il suo raggio, quanto devono essere "importanti" i posti
 * (misurato dalla lunghezza della voce di Wikipedia) e ogni quanto si può ricevere un avviso.
 */
enum class Mode(
    val label: String,
    val mapsMode: String,      // modalità per google.navigation: w = a piedi, b = bici, d = auto
    val minArticleLength: Int, // voci più corte = posti minori, scartati in bici e in auto
    val minGapMs: Long,        // pausa minima tra due avvisi
    val requeryMeters: Float,  // nuova ricerca dopo tanti metri...
    val requeryMs: Long,       // ...o dopo tanto tempo
) {
    WALK("A piedi", "w", 0, 20_000, 60f, 30_000),
    BIKE("In bici", "b", 3_000, 30_000, 120f, 45_000),
    CAR("In auto", "d", 6_000, 45_000, 150f, 60_000);

    /** Raggio di ricerca in metri. In auto lo sceglie l'utente. */
    fun radius(prefs: Prefs): Int = when (this) {
        WALK -> 150
        BIKE -> 350
        CAR -> prefs.radius
    }

    companion object {
        /** Velocità in m/s → modalità (sotto 9 km/h a piedi, sotto 25 km/h in bici). */
        fun fromSpeed(mps: Float): Mode = when {
            mps < 2.5f -> WALK
            mps < 7f -> BIKE
            else -> CAR
        }
    }
}

/** Dove si trova un punto rispetto alla direzione in cui ti muovi. */
enum class Side { AHEAD, RIGHT, LEFT, BEHIND;

    companion object {
        /**
         * Se ti muovi usa la direzione del GPS; se sei fermo usa la bussola ([compass], gradi dal nord vero).
         * null se non sappiamo dove sei rivolto.
         */
        fun of(from: Location, lat: Double, lon: Double, compass: Float? = null): Side? {
            val moving = from.hasBearing() && from.hasSpeed() && from.speed >= 0.8f
            val heading = if (moving) from.bearing else compass ?: return null
            val target = Location("poi").apply { latitude = lat; longitude = lon }
            val d = ((from.bearingTo(target) - heading + 540f) % 360f) - 180f
            return when {
                d >= -40f && d <= 40f -> AHEAD
                d > 40f && d <= 140f -> RIGHT
                d < -40f && d >= -140f -> LEFT
                else -> BEHIND
            }
        }
    }
}

/** Frasi lette ad alta voce (italiano e inglese; le altre lingue usano l'inglese). */
object Phrases {
    fun intro(lang: String, side: Side?, meters: Float): String {
        val it = lang == "it"
        val where = when (side) {
            Side.AHEAD -> if (it) "Davanti a te" else "Ahead of you"
            Side.RIGHT -> if (it) "Alla tua destra" else "On your right"
            Side.LEFT -> if (it) "Alla tua sinistra" else "On your left"
            Side.BEHIND -> if (it) "Alle tue spalle" else "Behind you"
            null -> if (it) "Qui vicino" else "Nearby"
        }
        return "$where, ${distance(lang, meters)}"
    }

    fun distance(lang: String, m: Float): String {
        val it = lang == "it"
        return if (m < 1000) {
            val r = ((m / 10).toInt() * 10).coerceAtLeast(10)
            if (it) "a $r metri" else "$r metres away"
        } else {
            val km = "%.1f".format(m / 1000)
            if (it) "a $km chilometri" else "$km kilometres away"
        }
    }

    fun sideShort(side: Side?): String? = when (side) {
        Side.AHEAD -> "davanti"
        Side.RIGHT -> "a destra"
        Side.LEFT -> "a sinistra"
        Side.BEHIND -> "alle spalle"
        null -> null
    }
}
