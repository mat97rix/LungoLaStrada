package it.esempio.lungolastrada

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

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

        section("3. Voce")
        root.addView(Switch(this).apply {
            text = "Leggi ad alta voce ogni punto di interesse"
            isChecked = prefs.voiceAuto
            textSize = 16f
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, v -> prefs.voiceAuto = v }
        })
        text("Mentre parla, la voce di Google Maps e la musica si abbassano. " +
            "Puoi sempre riascoltare con il pulsante \"Ascolta\" nella notifica.")
        button("Prova la voce") {
            PoiService.speak(this, "Qui vicino, a 300 metri: Duomo di Milano. " +
                "È la cattedrale della città, simbolo del capoluogo lombardo.")
        }

        section("4. Cosa segnalare")
        val selected = prefs.categories.toMutableSet()
        Category.entries.forEach { c ->
            root.addView(CheckBox(this).apply {
                text = c.label
                textSize = 16f
                isChecked = c in selected
                setOnCheckedChangeListener { _, v ->
                    if (v) selected += c else selected -= c
                    prefs.categories = selected
                }
            })
        }

        section("5. Avvio")
        text(if (PoiService.isRunning) "Stato: attivo" else "Stato: fermo")
        button(if (PoiService.isRunning) "Ferma ora" else "Avvia ora (anche senza Maps)", enabled = hasLocation()) {
            if (PoiService.isRunning) PoiService.stop(this) else PoiService.start(this)
            root.postDelayed({ render() }, 500)
        }

        section("Luoghi salvati")
        val saved = prefs.saved
        if (saved.isEmpty()) {
            text("Ancora nessuno. Tocca \"Salva\" su una notifica per ritrovare qui un posto da visitare con calma.")
        }
        saved.forEach { s -> savedRow(s) }
    }

    private fun savedRow(s: Prefs.Saved) {
        val when_ = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(s.savedAt))
        root.addView(TextView(this).apply {
            text = s.title
            textSize = 17f
            setPadding(0, dp(12), 0, 0)
        })
        text("Salvato il $when_")
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Button(this@MainActivity).apply {
                text = "Portami"
                setOnClickListener {
                    openSafely(
                        Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${s.lat},${s.lon}&mode=d"))
                            .setPackage(PoiService.MAPS_PACKAGE),
                        Intent(Intent.ACTION_VIEW, Uri.parse("geo:${s.lat},${s.lon}?q=${s.lat},${s.lon}"))
                    )
                }
            })
            if (s.url.isNotBlank()) addView(Button(this@MainActivity).apply {
                text = "Leggi"
                setOnClickListener { openSafely(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }
            })
            addView(Button(this@MainActivity).apply {
                text = "Rimuovi"
                setOnClickListener { prefs.removeSaved(s.id); render() }
            })
        })
    }

    private fun openSafely(vararg intents: Intent) {
        for (i in intents) {
            try { startActivity(i); return } catch (_: ActivityNotFoundException) {}
        }
        Toast.makeText(this, "Nessuna app per aprirlo", Toast.LENGTH_SHORT).show()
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
