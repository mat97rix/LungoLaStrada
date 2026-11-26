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
import android.os.IBinder
import android.os.Looper
import android.util.Log
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Servizio in primo piano: segue la posizione GPS e, quando passi vicino a un punto di interesse,
 * mostra una notifica con una breve spiegazione e il pulsante "Vai" (apre Google Maps).
 */
class PoiService : Service(), LocationListener {

    companion object {
        private const val TAG = "PoiService"
        const val ACTION_START = "it.esempio.lungolastrada.START"
        const val ACTION_STOP = "it.esempio.lungolastrada.STOP"
        const val ACTION_DISMISS = "it.esempio.lungolastrada.DISMISS"
        const val EXTRA_NOTIF_ID = "notif_id"

        private const val CH_STATUS = "stato"
        private const val CH_POI = "punti_interesse"
        private const val STATUS_ID = 1

        /** Nuova ricerca se ti sei spostato di almeno tanti metri... */
        private const val REQUERY_DISTANCE_M = 150f
        /** ...oppure se è passato questo tempo dall'ultima. */
        private const val REQUERY_TIME_MS = 60_000L
        /** Pausa minima tra due avvisi, per non riempirti di notifiche. */
        private const val MIN_GAP_BETWEEN_ALERTS_MS = 45_000L

        const val MAPS_PACKAGE = "com.google.android.apps.maps"

        @Volatile var isRunning = false
            private set

        fun start(ctx: Context) {
            val i = Intent(ctx, PoiService::class.java).setAction(ACTION_START)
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
    }

    private lateinit var prefs: Prefs
    private lateinit var lm: LocationManager
    private lateinit var nm: NotificationManager
    private var executor: ExecutorService? = null
    private val busy = AtomicBoolean(false)

    private var lastQueryLocation: Location? = null
    private var lastQueryTime = 0L
    @Volatile private var lastAlertTime = 0L
    /** Punti già segnalati in questo viaggio (non li ripete). */
    private val alreadyShown = HashSet<Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        lm = getSystemService(LocationManager::class.java)
        nm = getSystemService(NotificationManager::class.java)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISMISS -> {
                nm.cancel(intent.getIntExtra(EXTRA_NOTIF_ID, 0))
                if (!isRunning) stopSelf()
                return START_NOT_STICKY
            }
        }

        if (isRunning) return START_NOT_STICKY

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
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        executor?.shutdownNow()
        executor = null
        super.onDestroy()
    }

    // ---------- Posizione ----------

    private fun startLocationUpdates(): Boolean {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return false
        return try {
            var any = false
            if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5_000L, 25f, this, Looper.getMainLooper())
                any = true
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 15_000L, 50f, this, Looper.getMainLooper())
                any = true
            }
            any
        } catch (e: SecurityException) {
            false
        }
    }

    override fun onLocationChanged(location: Location) {
        val now = System.currentTimeMillis()
        val last = lastQueryLocation
        val moved = last == null || location.distanceTo(last) >= REQUERY_DISTANCE_M
        val stale = now - lastQueryTime >= REQUERY_TIME_MS
        if (!moved && !stale) return
        if (now - lastAlertTime < MIN_GAP_BETWEEN_ALERTS_MS) return
        if (!busy.compareAndSet(false, true)) return

        lastQueryLocation = location
        lastQueryTime = now
        val lat = location.latitude
        val lon = location.longitude
        val radius = prefs.radius
        val lang = prefs.lang

        executor?.execute {
            try {
                val poi = WikiRepo.nearby(lat, lon, radius, lang)
                    .firstOrNull { it.distance <= radius && it.id !in alreadyShown }
                if (poi != null) {
                    alreadyShown += poi.id
                    lastAlertTime = System.currentTimeMillis()
                    showPoiNotification(poi)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Ricerca fallita: ${e.message}")
            } finally {
                busy.set(false)
            }
        } ?: busy.set(false)
    }

    // Necessari su Android < 11, dove questi metodi non hanno un'implementazione di default.
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    // ---------- Notifiche ----------

    private fun createChannels() {
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "Servizio attivo", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Indica che l'app sta cercando punti di interesse lungo il percorso"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_POI, "Punti di interesse", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avvisi quando passi vicino a qualcosa di interessante"
                setSound(null, null) // solo a schermo, niente suono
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
        return Notification.Builder(this, CH_STATUS)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle("Lungo la strada è attivo")
            .setContentText("Ti avviso quando passi vicino a un punto di interesse")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Ferma", stop).build())
            .build()
    }

    private fun showPoiNotification(poi: Poi) {
        val notifId = (poi.id % Int.MAX_VALUE).toInt() + 100
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        // "Vai": avvia la navigazione di Google Maps verso il punto.
        val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${poi.lat},${poi.lon}&mode=d"))
            .setPackage(MAPS_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val go = PendingIntent.getActivity(this, notifId, navIntent, flags)

        // Tocco sulla notifica: apre la voce di Wikipedia.
        val readIntent = Intent(Intent.ACTION_VIEW, Uri.parse(poi.wikiUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val read = PendingIntent.getActivity(this, notifId + 1, readIntent, flags)

        val dismiss = PendingIntent.getService(
            this, notifId + 2,
            Intent(this, PoiService::class.java).setAction(ACTION_DISMISS).putExtra(EXTRA_NOTIF_ID, notifId),
            flags
        )

        val dist = if (poi.distance < 1000) "${poi.distance.toInt()} m" else "%.1f km".format(poi.distance / 1000)
        val subtitle = listOf(dist, poi.description).filter { it.isNotBlank() }.joinToString(" · ")
        val text = poi.extract.let { if (it.length > 450) it.take(447).trimEnd() + "…" else it }

        val n = Notification.Builder(this, CH_POI)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(poi.title)
            .setSubText(dist)
            .setContentText(subtitle)
            .setStyle(Notification.BigTextStyle().setBigContentTitle(poi.title).bigText("$subtitle\n\n$text"))
            .setContentIntent(read)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .addAction(Notification.Action.Builder(null, "Vai", go).build())
            .addAction(Notification.Action.Builder(null, "Leggi", read).build())
            .addAction(Notification.Action.Builder(null, "Ignora", dismiss).build())
            .build()

        nm.notify(notifId, n)
    }
}
