package it.esempio.lungolastrada

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * (Opzione avanzata) Osserva le notifiche: quando Google Maps mostra la sua notifica fissa di navigazione
 * avvia PoiService, quando sparisce lo ferma.
 * Legge solo le notifiche di Google Maps; tutte le altre vengono ignorate.
 */
class MapsNavListener : NotificationListenerService() {

    override fun onListenerConnected() {
        sync()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isMapsNavigation(sbn)) sync()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == PoiService.MAPS_PACKAGE) sync()
    }

    private fun isMapsNavigation(sbn: StatusBarNotification) =
        sbn.packageName == PoiService.MAPS_PACKAGE && sbn.isOngoing

    private fun sync() {
        if (!Prefs(this).autoWithMaps) return
        val navigating = try {
            activeNotifications?.any { isMapsNavigation(it) } == true
        } catch (_: Exception) {
            false
        }
        if (navigating && !PoiService.isRunning) PoiService.start(this, PoiService.Source.MAPS)
        if (!navigating) PoiService.stopIfStartedBy(this, PoiService.Source.MAPS)
    }
}
