package it.esempio.lungolastrada

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/**
 * Riconosce quando sali o scendi da un veicolo (auto, taxi, pullman, treno), anche se sei passeggero
 * e il telefono non è collegato all'auto. Usa il riconoscimento delle attività di Android,
 * che consuma pochissima batteria.
 */
object VehicleDetector {
    private const val ACTION = "it.esempio.lungolastrada.VEHICLE_TRANSITION"

    fun hasPermission(ctx: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        ctx.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun pendingIntent(ctx: Context): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, 42,
            Intent(ctx, VehicleReceiver::class.java).setAction(ACTION), flags)
    }

    private fun transition(type: Int) = ActivityTransition.Builder()
        .setActivityType(DetectedActivity.IN_VEHICLE)
        .setActivityTransition(type)
        .build()

    @SuppressLint("MissingPermission")
    fun enable(ctx: Context) {
        if (!hasPermission(ctx)) return
        val request = ActivityTransitionRequest(listOf(
            transition(ActivityTransition.ACTIVITY_TRANSITION_ENTER),
            transition(ActivityTransition.ACTIVITY_TRANSITION_EXIT),
        ))
        try {
            ActivityRecognition.getClient(ctx).requestActivityTransitionUpdates(request, pendingIntent(ctx))
                .addOnFailureListener { Log.w("VehicleDetector", "Non attivato: ${it.message}") }
        } catch (e: Exception) {
            Log.w("VehicleDetector", "Non attivato: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun disable(ctx: Context) {
        try {
            ActivityRecognition.getClient(ctx).removeActivityTransitionUpdates(pendingIntent(ctx))
        } catch (_: Exception) {
        }
    }
}

class VehicleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        // Dopo un riavvio o un aggiornamento la registrazione si perde: la rifacciamo.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (prefs.autoVehicle) VehicleDetector.enable(context)
            return
        }
        if (!prefs.autoVehicle || !ActivityTransitionResult.hasResult(intent)) return
        val event = ActivityTransitionResult.extractResult(intent)?.transitionEvents?.lastOrNull() ?: return
        if (event.activityType != DetectedActivity.IN_VEHICLE) return
        when (event.transitionType) {
            ActivityTransition.ACTIVITY_TRANSITION_ENTER ->
                if (!PoiService.isRunning) PoiService.start(context, PoiService.Source.VEHICLE)
            ActivityTransition.ACTIVITY_TRANSITION_EXIT ->
                PoiService.stopIfStartedBy(context, PoiService.Source.VEHICLE)
        }
    }
}
