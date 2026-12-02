package it.esempio.lungolastrada

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Quando il telefono si collega al Bluetooth dell'auto scelta nell'app, avvia Point of Interest
 * in modalità auto; quando si scollega, lo ferma (solo se l'aveva avviato lui).
 */
class CarBluetoothReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val car = Prefs(context).carBtAddress ?: return
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val address = try { device?.address } catch (_: SecurityException) { null } ?: return
        if (!address.equals(car, ignoreCase = true)) return

        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED ->
                if (!PoiService.isRunning) PoiService.start(context, PoiService.Source.CAR_BLUETOOTH)
            BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                PoiService.stopIfStartedBy(context, PoiService.Source.CAR_BLUETOOTH)
        }
    }
}
