package it.esempio.lungolastrada

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** Schermata unica: permessi, impostazioni, avvio/arresto. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    private fun render() {
        root.removeAllViews()

        heading("Lungo la strada")
        text("Mentre navighi con Google Maps, ti avvisa quando passi vicino a un punto di interesse, " +
            "con una breve spiegazione da Wikipedia. Tocca \"Vai\" per farti portare lì da Maps.")

        section("1. Permessi")
        step("Posizione", hasLocation()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            step("Posizione \"Consenti sempre\"", hasBackgroundLocation(), enabled = hasLocation()) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            step("Notifiche", hasNotifications()) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
            }
        }
        step("Accesso alle notifiche (per capire quando Maps naviga)", hasListenerAccess()) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        step("Nessuna limitazione batteria", ignoresBatteryOpt()) {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        }

        section("2. Impostazioni")
        root.addView(Switch(this).apply {
            text = "Attiva da sola quando Google Maps inizia a navigare"
            isChecked = prefs.autoWithMaps
            textSize = 16f
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, v -> prefs.autoWithMaps = v }
        })

        val radiusLabel = text("")
        fun updateRadius(v: Int) { radiusLabel.text = "Avvisami entro $v metri" }
        updateRadius(prefs.radius)
        root.addView(SeekBar(this).apply {
            max = (2000 - 100) / 50
            progress = (prefs.radius - 100) / 50
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 100 + p * 50
                    prefs.radius = v
                    updateRadius(v)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        val langs = listOf("it", "en", "fr", "de", "es")
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply { text = "Lingua spiegazioni: "; textSize = 16f })
            langs.forEach { l ->
                addView(Button(this@MainActivity).apply {
                    text = l.uppercase()
                    isEnabled = prefs.lang != l
                    setOnClickListener { prefs.lang = l; render() }
                })
            }
        })

        section("3. Avvio")
        text(if (PoiService.isRunning) "Stato: attivo" else "Stato: fermo")
        button(if (PoiService.isRunning) "Ferma ora" else "Avvia ora (anche senza Maps)", enabled = hasLocation()) {
            if (PoiService.isRunning) PoiService.stop(this) else PoiService.start(this)
            root.postDelayed({ render() }, 500)
        }
    }

    // ---------- Controlli permessi ----------

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun hasLocation() = granted(Manifest.permission.ACCESS_FINE_LOCATION)
    private fun hasBackgroundLocation() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    private fun hasNotifications() =
        Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
    private fun hasListenerAccess(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return enabled.contains(packageName)
    }
    private fun ignoresBatteryOpt() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    // ---------- Piccoli helper UI ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun heading(s: String) = root.addView(TextView(this).apply {
        text = s; textSize = 26f; setPadding(0, 0, 0, dp(8))
    })

    private fun section(s: String) = root.addView(TextView(this).apply {
        text = s; textSize = 19f; setPadding(0, dp(24), 0, dp(6))
    })

    private fun text(s: String): TextView = TextView(this).apply {
        text = s; textSize = 16f; setPadding(0, dp(4), 0, dp(4))
    }.also { root.addView(it) }

    private fun button(label: String, enabled: Boolean = true, onClick: () -> Unit) = root.addView(Button(this).apply {
        text = label
        isEnabled = enabled
        setOnClickListener { onClick() }
    })

    private fun step(label: String, done: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
        if (done) {
            text("✓  $label")
        } else {
            button("Concedi: $label", enabled, onClick)
        }
    }
}
