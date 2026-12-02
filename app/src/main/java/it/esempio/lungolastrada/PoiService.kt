package it.esempio.lungolastrada

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Servizio in primo piano: segue la posizione, capisce se sei a piedi, in bici o in auto,
 * e quando passi vicino a un punto di interesse lo annuncia (notifica + voce),
 * dicendo anche da che parte si trova.
 */
class PoiService : Service(), LocationListener {

    /** Chi ha avviato il servizio: serve per sapere chi può fermarlo da solo. */
    enum class Source { MANUAL, CAR_BLUETOOTH, MAPS }

    companion object {
        private const val TAG = "PoiService"
        const val ACTION_START = "it.esempio.lungolastrada.START"
        const val ACTION_STOP = "it.esempio.lungolastrada.STOP"
        const val ACTION_SPEAK = "it.esempio.lungolastrada.SPEAK"
        const val ACTION_SAVE = "it.esempio.lungolastrada.SAVE"

        const val EXTRA_SOURCE = "source"
        const val EXTRA_TEXT = "text"
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val EXTRA_URL = "url"

        private const val CH_STATUS = "stato"
        private const val CH_POI = "punti_interesse_2"
        private const val STATUS_ID = 1

        const val MAPS_PACKAGE = "com.google.android.apps.maps"

        @Volatile var isRunning = false
            private set
        @Volatile var source: Source = Source.MANUAL
            private set
        @Volatile var currentMode: Mode = Mode.WALK
            private set

        fun start(ctx: Context, from: Source = Source.MANUAL) {
            val i = Intent(ctx, PoiService::class.java).setAction(ACTION_START).putExtra(EXTRA_SOURCE, from.name)
            try {
                ctx.startForegroundService(i)
            } catch (e: Exception) {
                // Android può impedire l'avvio da background (es. ottimizzazione batteria attiva).
                Log.w(TAG, "Avvio non consentito: ${e.message}")
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, PoiService::class.java))
        }

        /** Ferma il servizio solo se era stato avviato da quella fonte (es. il Bluetooth dell'auto). */
        fun stopIfStartedBy(ctx: Context, from: Source) {
            if (isRunning && source == from) stop(ctx)
        }

        /** Fa pronunciare un testo. */
        fun speak(ctx: Context, text: String) {
            try {
                ctx.startService(Intent(ctx, PoiService::class.java).setAction(ACTION_SPEAK).putExtra(EXTRA_TEXT, text))
            } catch (e: Exception) {
                Log.w(TAG, "Voce non disponibile: ${e.message}")
            }
        }
    }

    private lateinit var prefs: Prefs
    private lateinit var lm: LocationManager
    private lateinit var nm: NotificationManager
    private lateinit var speaker: Speaker
    private val main = Handler(Looper.getMainLooper())
    private var executor: ExecutorService? = null
    private val busy = AtomicBoolean(false)

    private var lastQueryLocation: Location? = null
    private var lastQueryTime = 0L
    @Volatile private var lastAlertTime = 0L
    /** Punti già segnalati in questo giro (non li ripete). */
    private val alreadyShown = HashSet<Long>()

    // Rilevamento della modalità: media della velocità + conferma su più letture.
    private var speedAvg = -1f
    private var candidate: Mode? = null
    private var candidateCount = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        lm = getSystemService(LocationManager::class.java)
        nm = getSystemService(NotificationManager::class.java)
        speaker = Speaker(this, prefs) { if (!isRunning) stopSelf() }
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SPEAK -> {
                val text = intent.getStringExtra(EXTRA_TEXT)
                if (text.isNullOrBlank()) { if (!isRunning) stopSelf() } else speaker.speak(text, prefs.lang)
                return START_NOT_STICKY
            }
            ACTION_SAVE -> {
                val added = prefs.addSaved(savedFrom(intent))
                Toast.makeText(this, if (added) "Salvato tra i luoghi da visitare" else "Era già salvato", Toast.LENGTH_SHORT).show()
                if (!isRunning) stopSelf()
                return START_NOT_STICKY
            }
        }

        if (isRunning) return START_NOT_STICKY

        val from = intent?.getStringExtra(EXTRA_SOURCE)?.let { n -> Source.entries.firstOrNull { it.name == n } } ?: Source.MANUAL
        source = from
        currentMode = prefs.modePref ?: if (from == Source.MANUAL) Mode.WALK else Mode.CAR

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(STATUS_ID, statusNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(STATUS_ID, statusNotification())
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground fallito: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startLocationUpdates()) {
            stopSelf()
            return START_NOT_STICKY
        }
        executor = Executors.newSingleThreadExecutor()
        isRunning = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        source = Source.MANUAL
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        executor?.shutdownNow()
        executor = null
        speaker.shutdown()
        super.onDestroy()
    }

    // ---------- Posizione e modalità ----------

    private fun startLocationUpdates(): Boolean {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return false
        return try {
            var any = false
            if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 4_000L, 15f, this, Looper.getMainLooper())
                any = true
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 15_000L, 40f, this, Looper.getMainLooper())
                any = true
            }
            any
        } catch (e: SecurityException) {
            false
        }
    }

    private fun updateMode(loc: Location) {
        val fixed = prefs.modePref
        if (fixed != null) { setMode(fixed); return }
        if (loc.provider != LocationManager.GPS_PROVIDER || !loc.hasSpeed()) return

        speedAvg = if (speedAvg < 0) loc.speed else speedAvg * 0.7f + loc.speed * 0.3f
        val m = Mode.fromSpeed(speedAvg)
        if (m == currentMode) { candidate = null; candidateCount = 0; return }
        if (m == candidate) candidateCount++ else { candidate = m; candidateCount = 1 }
        // Uscire dalla modalità auto richiede più conferme: un semaforo o una coda non ti fanno "scendere".
        val needed = if (currentMode == Mode.CAR) 10 else 3
        if (candidateCount >= needed) {
            setMode(m)
            candidate = null
            candidateCount = 0
        }
    }

    private fun setMode(m: Mode) {
        if (m == currentMode) return
        currentMode = m
        lastQueryLocation = null // nuova ricerca subito, con il nuovo raggio
        nm.notify(STATUS_ID, statusNotification())
    }

    override fun onLocationChanged(location: Location) {
        updateMode(location)
        val mode = currentMode

        val now = System.currentTimeMillis()
        val last = lastQueryLocation
        val moved = last == null || location.distanceTo(last) >= mode.requeryMeters
        val stale = now - lastQueryTime >= mode.requeryMs
        if (!moved && !stale) return
        if (now - lastAlertTime < mode.minGapMs) return
        val ex = executor ?: return
        if (!busy.compareAndSet(false, true)) return

        lastQueryLocation = location
        lastQueryTime = now
        val here = Location(location)
        val radius = mode.radius(prefs)
        val lang = prefs.lang
        val cats = prefs.categories

        ex.execute {
            try {
                val poi = WikiRepo.nearby(here.latitude, here.longitude, radius, lang, cats)
                    .asSequence()
                    .filter { it.distance <= radius && it.id !in alreadyShown }
                    .filter { it.articleLength >= mode.minArticleLength }
                    .map { it to Side.of(here, it.lat, it.lon) }
                    // In auto e in bici non ha senso annunciare ciò che hai già superato.
                    .filter { (_, side) -> mode == Mode.WALK || side != Side.BEHIND }
                    .firstOrNull()
                if (poi != null) {
                    val (p, side) = poi
                    alreadyShown += p.id
                    lastAlertTime = System.currentTimeMillis()
                    prefs.addHistory(Prefs.Saved(p.id, p.title, p.lat, p.lon, p.wikiUrl, System.currentTimeMillis()))
                    showPoiNotification(p, side, mode)
                    if (prefs.voiceAuto) {
                        val text = spokenText(p, side, lang)
                        main.post { speaker.speak(text, lang) }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Ricerca fallita: ${e.message}")
            } finally {
                busy.set(false)
            }
        }
    }

    // Necessari su Android < 11, dove questi metodi non hanno un'implementazione di default.
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    // ---------- Testi ----------

    /** Testo letto ad alta voce: direzione, distanza, nome e le prime due frasi. */
    private fun spokenText(poi: Poi, side: Side?, lang: String): String {
        val sentences = poi.extract.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        val short = sentences.take(2).joinToString(" ").let { if (it.length > 350) it.take(350) else it }
        return "${Phrases.intro(lang, side, poi.distance)}: ${poi.title}. $short"
    }

    private fun savedFrom(intent: Intent) = Prefs.Saved(
        id = intent.getLongExtra(EXTRA_ID, 0),
        title = intent.getStringExtra(EXTRA_TITLE) ?: "",
        lat = intent.getDoubleExtra(EXTRA_LAT, 0.0),
        lon = intent.getDoubleExtra(EXTRA_LON, 0.0),
        url = intent.getStringExtra(EXTRA_URL) ?: "",
        savedAt = System.currentTimeMillis(),
    )

    // ---------- Notifiche ----------

    private fun createChannels() {
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "Servizio attivo", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Indica che l'app sta cercando punti di interesse intorno a te"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_POI, "Punti di interesse", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avvisi quando passi vicino a qualcosa di interessante"
                setSound(null, null) // il suono lo fa la voce, se attiva
                enableVibration(true)
            }
        )
    }

    private fun statusNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, PoiService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val mode = currentMode
        val r = mode.radius(prefs)
        val auto = if (prefs.modePref == null) " (automatico)" else ""
        return Notification.Builder(this, CH_STATUS)
            .setSmallIcon(R.drawable.ic_stat_poi)
            .setContentTitle("Point of Interest · ${mode.label}$auto")
            .setContentText("Ti avviso entro ${if (r < 1000) "$r m" else "%.1f km".format(r / 1000f)}")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Ferma", stop).build())
            .build()
    }

    private fun showPoiNotification(poi: Poi, side: Side?, mode: Mode) {
        val notifId = (poi.id % 1_000_000).toInt() * 4 + 100
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        // Tocco sulla notifica: apre la voce di Wikipedia.
        val readIntent = Intent(Intent.ACTION_VIEW, Uri.parse(poi.wikiUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val read = PendingIntent.getActivity(this, notifId + 1, readIntent, flags)

        val dist = if (poi.distance < 1000) "${poi.distance.toInt()} m" else "%.1f km".format(poi.distance / 1000)
        val where = listOfNotNull(dist, Phrases.sideShort(side)).joinToString(" ")
        val subtitle = listOf(where, poi.description.ifBlank { poi.category.label })
            .filter { it.isNotBlank() }.joinToString(" · ")
        val text = poi.extract.let { if (it.length > 450) it.take(447).trimEnd() + "…" else it }
        val footer = if (mode == Mode.CAR) "\n\nLo trovi in \"Visti di recente\" quando ti fermi." else ""

        val b = Notification.Builder(this, CH_POI)
            .setSmallIcon(R.drawable.ic_stat_poi)
            .setContentTitle(poi.title)
            .setSubText(poi.category.label)
            .setContentText(subtitle)
            .setStyle(Notification.BigTextStyle().setBigContentTitle(poi.title).bigText("$subtitle\n\n$text$footer"))
            .setContentIntent(read)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)

        // In auto niente pulsanti: si ascolta e basta, il posto resta nel diario.
        if (mode != Mode.CAR) {
            val navIntent = Intent(Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=${poi.lat},${poi.lon}&mode=${mode.mapsMode}"))
                .setPackage(MAPS_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val go = PendingIntent.getActivity(this, notifId, navIntent, flags)
            val listen = PendingIntent.getService(
                this, notifId + 2,
                Intent(this, PoiService::class.java).setAction(ACTION_SPEAK)
                    .putExtra(EXTRA_TEXT, spokenText(poi, side, prefs.lang)),
                flags
            )
            val save = PendingIntent.getService(
                this, notifId + 3,
                Intent(this, PoiService::class.java).setAction(ACTION_SAVE)
                    .putExtra(EXTRA_ID, poi.id).putExtra(EXTRA_TITLE, poi.title)
                    .putExtra(EXTRA_LAT, poi.lat).putExtra(EXTRA_LON, poi.lon).putExtra(EXTRA_URL, poi.wikiUrl),
                flags
            )
            b.addAction(Notification.Action.Builder(null, "Vai", go).build())
                .addAction(Notification.Action.Builder(null, "Ascolta", listen).build())
                .addAction(Notification.Action.Builder(null, "Salva", save).build())
        }

        WikiRepo.thumbnail(poi.thumbUrl)?.let { b.setLargeIcon(it) }
        nm.notify(notifId, b.build())
    }
}
