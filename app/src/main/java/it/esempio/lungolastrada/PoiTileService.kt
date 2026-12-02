package it.esempio.lungolastrada

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Riquadro nelle impostazioni rapide (la tendina che scorre dall'alto):
 * un tocco per accendere o spegnere Point of Interest, comodo quando esci a piedi.
 */
class PoiTileService : TileService() {

    private val main = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        refresh()
    }

    override fun onClick() {
        if (PoiService.isRunning) {
            PoiService.stop(this)
            main.postDelayed({ refresh() }, 500)
            return
        }
        PoiService.start(this)
        // Su alcune versioni Android non lascia partire il servizio da qui: in quel caso apriamo l'app,
        // che lo avvia subito.
        main.postDelayed({
            if (!PoiService.isRunning) openAppAndStart()
            refresh()
        }, 900)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openAppAndStart() {
        val i = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_START_FROM_SHORTCUT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val on = PoiService.isRunning
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Point of Interest"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (on) PoiService.currentMode.label else "Spento"
        }
        tile.updateTile()
    }
}
