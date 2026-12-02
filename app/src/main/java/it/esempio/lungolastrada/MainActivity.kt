package it.esempio.lungolastrada

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/** Schermata principale: stato, configurazione, impostazioni e luoghi salvati. */
class MainActivity : Activity(), TextToSpeech.OnInitListener {

    companion object {
        /** Usata dalla scorciatoia sull'icona e dal riquadro delle impostazioni rapide. */
        const val ACTION_START_FROM_SHORTCUT = "it.esempio.lungolastrada.START_FROM_SHORTCUT"
    }

    /** Palette: blu-petrolio dei cartelli turistici, ambra, carta calda. */
    private object C {
        val BG = 0xFFF4F1EA.toInt()
        val CARD = Color.WHITE
        val INK = 0xFF1C2B2F.toInt()
        val MUTED = 0xFF5F6D70.toInt()
        val LINE = 0xFFE4DED2.toInt()
        val PRIMARY = 0xFF12343B.toInt()
        val PRIMARY_SOFT = 0xFFE3ECEC.toInt()
        val ACCENT = 0xFFE8A33D.toInt()
        val GOOD = 0xFF2E7D5B.toInt()
    }

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var topInset = 0
    private var bottomInset = 0

    // ---------- Ciclo di vita ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (!prefs.onboarded) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(C.BG)
            isFillViewport = true
            addView(content)
        }
        setContentView(scroll)
        goEdgeToEdge()
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val (t, b) = systemBarInsets(insets)
            if (t != topInset || b != bottomInset) {
                topInset = t; bottomInset = b
                render()
            }
            insets
        }
        tts = TextToSpeech(this, this)
        if (prefs.autoVehicle) VehicleDetector.enable(this)
        handleStartIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleStartIntent(intent)
    }

    private fun handleStartIntent(i: Intent?) {
        if (!::content.isInitialized) return
        if (i?.action == ACTION_START_FROM_SHORTCUT && hasLocation() && !PoiService.isRunning) {
            PoiService.start(this)
            content.postDelayed({ render() }, 600)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) render()
    }

    override fun onDestroy() {
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
        if (requestCode == 4 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) pickCar()
        if (requestCode == 5) {
            val ok = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            prefs.autoVehicle = ok
            if (ok) VehicleDetector.enable(this)
            render()
        }
    }

    // ---------- Schermata ----------

    private fun render() {
        content.removeAllViews()
        header()
        crashCard()
        if (steps().any { !it.done }) setupCard()
        placesCard()
        modeCard()
        autoStartCard()
        voiceCard()
        categoriesCard()
        offlineCard()
        historyCard()
        savedCard()
        creditsCard()
        content.addView(View(this), LinearLayout.LayoutParams(1, bottomInset + dp(28)))
    }

    private fun header() {
        val running = PoiService.isRunning
        val h = vbox().apply {
            setBackgroundColor(C.PRIMARY)
            setPadding(dp(22), topInset + dp(24), dp(22), dp(26))
        }
        h.addView(label("Point of Interest", 30f, Color.WHITE, bold = true))
        h.addView(label("Ti racconta cosa c'è intorno a te, a piedi, in bici o in auto.",
            15f, 0xCCFFFFFF.toInt()).apply { setPadding(0, dp(6), 0, dp(18)) })

        val pill = label(if (running) "●  Attivo · ${PoiService.currentMode.label}" else "○  In pausa", 13f, Color.WHITE, bold = true).apply {
            background = rounded(if (running) C.GOOD else 0x33FFFFFF, 50)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        h.addView(pill, wrap().apply { bottomMargin = dp(16) })

        val canStart = hasLocation()
        val main = pillButton(
            when {
                !canStart -> "Concedi prima la posizione"
                running -> "Ferma"
                else -> "Avvia ora"
            },
            fill = if (running) Color.WHITE else C.ACCENT,
            textColor = C.INK,
            enabled = canStart,
        ) {
            if (PoiService.isRunning) PoiService.stop(this) else PoiService.start(this)
            content.postDelayed({ render() }, 600)
        }
        h.addView(main, matchWidth())

        val autoHint = when {
            prefs.carBtName != null -> "In auto parte da sola quando ti colleghi a ${prefs.carBtName}."
            prefs.autoVehicle -> "Parte da sola quando sali su un veicolo."
            prefs.autoWithMaps && hasListenerAccess() -> "Parte da sola quando avvii una navigazione in Google Maps."
            else -> null
        }
        if (autoHint != null) {
            h.addView(label(autoHint, 13f, 0xB3FFFFFF.toInt())
                .apply { setPadding(0, dp(12), 0, 0); gravity = Gravity.CENTER_HORIZONTAL }, matchWidth())
        }
        content.addView(h, matchWidth())
    }

    // ----- Configurazione -----

    private class Step(val label: String, val hint: String?, val done: Boolean, val enabled: Boolean, val action: () -> Unit)

    private fun steps(): List<Step> {
        val list = ArrayList<Step>()
        list += Step("Posizione", null, hasLocation(), true) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            list += Step("Posizione \"Consenti sempre\"", "Serve per seguirti anche a schermo spento o mentre usi altre app.",
                hasBackgroundLocation(), hasLocation()) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            list += Step("Notifiche", null, hasNotifications(), true) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
            }
        }
        list += Step("Nessuna limitazione batteria", "Altrimenti Android può fermare l'app durante il giro.",
            ignoresBatteryOpt(), true) {
            open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        return list
    }

    private fun setupCard() {
        val s = steps()
        val card = card("Configurazione", "${s.count { it.done }} di ${s.size} pronti")
        s.forEach { st ->
            val row = hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
            row.addView(label(if (st.done) "✓" else "○", 18f, if (st.done) C.GOOD else C.MUTED, bold = true),
                LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.WRAP_CONTENT))
            val texts = vbox()
            texts.addView(label(st.label, 16f, if (st.done) C.MUTED else C.INK, bold = !st.done))
            if (!st.done && st.hint != null) texts.addView(label(st.hint, 13f, C.MUTED).apply { setPadding(0, dp(2), dp(8), 0) })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!st.done) {
                row.addView(pillButton("Concedi", C.PRIMARY, Color.WHITE, st.enabled, small = true) { st.action() })
            }
            card.addView(row, matchWidth())
        }
    }

    // ----- Come ti muovi -----

    private fun modeCard() {
        val card = card("Come ti muovi", null)
        val current = prefs.modePref
        val options = listOf<Pair<Mode?, String>>(null to "Automatico") + Mode.entries.map { it to it.label }
        val chips = hbox()
        options.forEach { (m, name) ->
            chips.addView(chip(name, current == m) {
                prefs.modePref = m
                render()
            }, wrap().apply { rightMargin = dp(8) })
        }
        card.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, matchWidth())

        val explain = when (current) {
            null -> "Capisce da solo se cammini, pedali o guidi, dalla velocità, e si adatta."
            Mode.WALK -> "Entro 150 m, anche i posti piccoli: fontane, palazzi, chiesette. Ti dice se sono a destra o a sinistra."
            Mode.BIKE -> "Entro 350 m, solo i posti più interessanti, e non quelli che hai già superato."
            Mode.CAR -> "Solo i posti notevoli, solo a voce e senza pulsanti da toccare. Li ritrovi in \"Visti di recente\" quando ti fermi."
        }
        card.addView(label(explain, 14f, C.MUTED).apply { setPadding(0, dp(10), 0, 0) })

        if (current == null || current == Mode.CAR) {
            divider(card)
            card.addView(switchRow("Sono passeggero",
                "In auto tornano i pulsanti Vai, Di più e Salva. Vale per questo viaggio: quando fermi l'app si azzera.",
                PoiService.passenger) { PoiService.setPassenger(this, it) })
        }

        if (current == null || current == Mode.CAR) {
            divider(card)
            card.addView(fieldLabel("Raggio in auto").apply { setPadding(0, 0, 0, dp(4)) })
            val value = label("", 22f, C.INK, bold = true)
            fun show(v: Int) { value.text = if (v < 1000) "$v m" else "%.1f km".format(v / 1000f) }
            show(prefs.radius)
            card.addView(value)
            card.addView(seek(max = (2000 - 200) / 50, progress = ((prefs.radius - 200) / 50).coerceAtLeast(0)) { p ->
                val v = 200 + p * 50
                prefs.radius = v
                show(v)
            }, matchWidth().apply { topMargin = dp(4) })
        }
    }

    // ----- Avvio automatico -----

    private fun autoStartCard() {
        val card = card("Avvio automatico", null)

        // Su un veicolo, anche da passeggero
        card.addView(switchRow("Quando sono su un veicolo",
            "Parte da sola quando Android riconosce che sei in auto, in pullman o in treno, anche da passeggero. " +
                "Si ferma quando scendi.",
            prefs.autoVehicle) { on ->
            if (on) {
                if (VehicleDetector.hasPermission(this)) {
                    prefs.autoVehicle = true
                    VehicleDetector.enable(this)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), 5)
                }
            } else {
                prefs.autoVehicle = false
                VehicleDetector.disable(this)
            }
        })

        divider(card)
        // In auto: Bluetooth
        card.addView(label("Bluetooth dell'auto", 16f, C.INK, bold = true))
        val carName = prefs.carBtName
        card.addView(label(
            if (carName != null) "Parte quando il telefono si collega a $carName e si ferma quando scendi."
            else "Scegli il Bluetooth della tua auto: l'app partirà da sola quando sali.",
            14f, C.MUTED).apply { setPadding(0, dp(2), 0, dp(10)) })
        val row = hbox()
        row.addView(pillButton(if (carName == null) "Scegli l'auto" else "Cambia auto", C.PRIMARY, Color.WHITE, true, small = true) {
            pickCar()
        }, wrap().apply { rightMargin = dp(8) })
        if (carName != null) {
            row.addView(pillButton("Rimuovi", Color.TRANSPARENT, C.MUTED, true, small = true) {
                prefs.carBtAddress = null; prefs.carBtName = null; render()
            })
        }
        card.addView(row)

        divider(card)
        card.addView(label("A piedi o in bici", 16f, C.INK, bold = true))
        card.addView(label("Scorri dall'alto per aprire le impostazioni rapide, tocca la matita e aggiungi il riquadro " +
            "\"Point of Interest\": lo accendi con un tocco. Oppure tieni premuta l'icona dell'app → \"Avvia ora\".",
            14f, C.MUTED).apply { setPadding(0, dp(2), 0, 0) })

        divider(card)
        card.addView(switchRow("Con Google Maps (avanzato)",
            "Parte quando avvii una navigazione in Maps. Richiede l'accesso alle notifiche: l'app legge solo quella di Maps.",
            prefs.autoWithMaps) { prefs.autoWithMaps = it; render() })
        if (prefs.autoWithMaps && !hasListenerAccess()) {
            card.addView(label("Se il permesso è bloccato: Info app → ⋮ → Consenti impostazioni con restrizioni.",
                13f, C.MUTED).apply { setPadding(0, dp(6), 0, dp(8)) })
            card.addView(pillButton("Concedi accesso alle notifiche", C.PRIMARY_SOFT, C.PRIMARY, true, small = true) {
                open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
        }
    }

    private fun pickCar() {
        if (Build.VERSION.SDK_INT >= 31 && !granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 4)
            return
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        val devices = try { adapter?.bondedDevices?.toList() } catch (_: SecurityException) { null } ?: emptyList()
        if (devices.isEmpty()) {
            Toast.makeText(this, "Nessun dispositivo Bluetooth associato. Collega prima il telefono all'auto.", Toast.LENGTH_LONG).show()
            return
        }
        val names = devices.map { d -> (try { d.name } catch (_: SecurityException) { null }) ?: d.address }
        AlertDialog.Builder(this)
            .setTitle("Qual è la tua auto?")
            .setItems(names.toTypedArray()) { _, which ->
                prefs.carBtAddress = devices[which].address
                prefs.carBtName = names[which]
                render()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    // ----- Voce -----

    private val languages = listOf("it" to "Italiano", "en" to "English", "fr" to "Français", "de" to "Deutsch", "es" to "Español")

    private val samples = mapOf(
        "it" to "Alla tua sinistra, a 120 metri: Castello Sforzesco. È una grande fortezza del Quattrocento, oggi sede di musei e collezioni d'arte.",
        "en" to "On your left, 120 metres away: Sforza Castle. A large fifteenth-century fortress, now home to museums and art collections.",
        "fr" to "À proximité, à 300 mètres : le château des Sforza. Une grande forteresse du quinzième siècle, qui abrite aujourd'hui des musées.",
        "de" to "In der Nähe, 300 Meter entfernt: das Castello Sforzesco. Eine große Festung aus dem fünfzehnten Jahrhundert, heute ein Museum.",
        "es" to "Cerca, a 300 metros: el Castillo Sforzesco. Una gran fortaleza del siglo quince, hoy sede de museos.",
    )

    private fun voiceCard() {
        val card = card("Voce", null)
        card.addView(switchRow("Leggi ad alta voce", "Nome, distanza e due frasi. Maps e la musica si abbassano mentre parla.",
            prefs.voiceAuto) { prefs.voiceAuto = it })
        divider(card)

        card.addView(fieldLabel("Lingua delle spiegazioni"))
        val chips = hbox()
        languages.forEach { (code, name) ->
            chips.addView(chip(name, prefs.lang == code) {
                if (prefs.lang != code) {
                    prefs.lang = code
                    prefs.voiceName = null
                    render()
                }
            }, wrap().apply { rightMargin = dp(8) })
        }
        card.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, matchWidth())

        card.addView(fieldLabel("Timbro"))
        val engine = tts
        val voices = if (ttsReady && engine != null) Speaker.voicesFor(engine, prefs.lang) else emptyList()
        when {
            !ttsReady -> card.addView(label("Caricamento delle voci…", 14f, C.MUTED))
            voices.isEmpty() -> card.addView(label(
                "Nessuna voce installata per questa lingua. Aggiungila da Impostazioni sintesi vocale, qui sotto.",
                14f, C.MUTED))
            else -> card.addView(voicePicker(voices), matchWidth())
        }

        card.addView(fieldLabel("Velocità"))
        val rateLabel = label("", 14f, C.MUTED)
        fun showRate(r: Float) {
            rateLabel.text = when {
                r < 0.95f -> "Più lenta"
                r > 1.05f -> "Più veloce"
                else -> "Normale"
            }
        }
        showRate(prefs.speechRate)
        card.addView(rateLabel)
        card.addView(seek(max = 12, progress = ((prefs.speechRate - 0.7f) / 0.05f).toInt().coerceIn(0, 12)) { p ->
            val r = 0.7f + p * 0.05f
            prefs.speechRate = r
            showRate(r)
        }, matchWidth())

        val buttons = hbox().apply { setPadding(0, dp(12), 0, 0) }
        buttons.addView(pillButton("▶  Ascolta un esempio", C.PRIMARY, Color.WHITE, ttsReady, small = true) { preview() },
            wrap().apply { rightMargin = dp(8) })
        buttons.addView(pillButton("Altre voci", C.PRIMARY_SOFT, C.PRIMARY, true, small = true) {
            open(Intent("com.android.settings.TTS_SETTINGS"), Intent(Settings.ACTION_SETTINGS))
        })
        card.addView(buttons)
        card.addView(label("Per voci più naturali installa \"Servizi di sintesi vocale di Google\" dal Play Store " +
            "e scegli le voci \"di alta qualità\" in Altre voci.", 13f, C.MUTED).apply { setPadding(0, dp(10), 0, 0) })
    }

    private fun voicePicker(voices: List<Voice>): View {
        val names = voices.mapIndexed { i, v ->
            val q = when {
                v.quality >= Voice.QUALITY_VERY_HIGH -> "molto naturale"
                v.quality >= Voice.QUALITY_HIGH -> "naturale"
                else -> "standard"
            }
            val region = v.locale.displayCountry.ifBlank { null }
            listOfNotNull("Voce ${i + 1}", q, region, if (v.isNetworkConnectionRequired) "online" else null)
                .joinToString(" · ")
        }
        val current = voices.indexOfFirst { it.name == prefs.voiceName }.let { if (it < 0) 0 else it }
        return Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, names)
            setSelection(current, false)
            var shown = current
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    // Android chiama questo metodo anche all'apertura: reagisci solo a un cambio vero.
                    if (position == shown) return
                    shown = position
                    prefs.voiceName = voices[position].name
                    preview()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
    }

    private fun preview() {
        val engine = tts ?: return
        if (!ttsReady) return
        Speaker.apply(engine, prefs, prefs.lang)
        engine.speak(samples[prefs.lang] ?: samples.getValue("it"), TextToSpeech.QUEUE_FLUSH, null, "anteprima")
    }

    // ----- Categorie -----

    private fun categoriesCard() {
        val card = card("Cosa segnalare", "Tocca per attivare o escludere")
        val selected = prefs.categories.toMutableSet()
        Category.entries.chunked(2).forEach { pair ->
            val row = hbox().apply { setPadding(0, dp(4), 0, dp(4)) }
            pair.forEachIndexed { i, c ->
                lateinit var view: TextView
                view = chip(c.label, c in selected) {
                    if (c in selected) selected -= c else selected += c
                    prefs.categories = selected
                    styleChip(view, c in selected)
                }
                view.gravity = Gravity.CENTER
                row.addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i == 0) rightMargin = dp(8)
                })
            }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(8) })
            card.addView(row, matchWidth())
        }
    }

    // ----- Rapporto errori -----

    private fun crashCard() {
        val report = CrashReport.pending(this) ?: return
        val card = card("L'app si è chiusa per un errore", null)
        card.addView(label("Puoi inviarmi il rapporto tecnico per aiutarmi a correggerlo. Contiene solo il modello " +
            "del telefono e i dettagli dell'errore: nessuna posizione né dato personale.", 14f, C.MUTED))
        val row = hbox().apply { setPadding(0, dp(12), 0, 0) }
        row.addView(pillButton("Invia rapporto", C.PRIMARY, Color.WHITE, true, small = true) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Point of Interest: rapporto errore")
                putExtra(Intent.EXTRA_TEXT, report)
            }
            try { startActivity(Intent.createChooser(send, "Invia il rapporto con…")) } catch (_: Exception) {}
            CrashReport.clear(this)
            render()
        }, wrap().apply { rightMargin = dp(8) })
        row.addView(pillButton("Ignora", Color.TRANSPARENT, C.MUTED, true, small = true) {
            CrashReport.clear(this); render()
        })
        card.addView(row)
    }

    // ----- Mappa e diario -----

    private fun placesCard() {
        val todayCount = DiaryShare.today(prefs).size
        val card = card("I tuoi luoghi",
            if (todayCount > 0) "oggi: $todayCount" else null)
        val row = hbox()
        row.addView(pillButton("Mappa", C.PRIMARY, Color.WHITE, true, small = true) {
            startActivity(Intent(this, MapActivity::class.java))
        }, wrap().apply { rightMargin = dp(8) })
        row.addView(pillButton("Condividi il diario di oggi", C.PRIMARY_SOFT, C.PRIMARY, todayCount > 0, small = true) {
            try { DiaryShare.share(this, DiaryShare.today(prefs)) } catch (e: Exception) {
                Toast.makeText(this, "Non riesco a creare l'immagine", Toast.LENGTH_SHORT).show()
            }
        })
        card.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, matchWidth())
        if (todayCount == 0) {
            card.addView(label("Quando l'app ti avrà segnalato qualche posto, qui potrai condividere il diario della giornata.",
                13f, C.MUTED).apply { setPadding(0, dp(10), 0, 0) })
        }
    }

    // ----- Offline -----

    private var downloading = false

    private fun offlineCard() {
        val card = card("Senza rete", null)
        card.addView(label("Scarica i posti della zona in cui ti trovi (10 km intorno): funzioneranno anche in montagna " +
            "o all'estero senza internet. Le foto e il \"Di più\" richiedono comunque la rete.", 14f, C.MUTED))
        val status = label("", 14f, C.INK).apply { setPadding(0, dp(8), 0, 0) }
        card.addView(status)
        card.addView(pillButton(if (downloading) "Scaricamento in corso…" else "Scarica questa zona",
            C.PRIMARY, Color.WHITE, !downloading && hasLocation(), small = true) {
            downloadHere(status)
        }, wrap().apply { topMargin = dp(10) })

        val areas = WikiRepo.Offline.areas(this)
        areas.forEach { a ->
            divider(card)
            val row = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
            val texts = vbox()
            texts.addView(label(a.name, 16f, C.INK, bold = true))
            texts.addView(label("${a.count} posti · ${a.lang.uppercase()}", 13f, C.MUTED))
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(pillButton("Elimina", Color.TRANSPARENT, C.MUTED, true, small = true) {
                WikiRepo.Offline.delete(a); render()
            })
            card.addView(row, matchWidth())
        }
    }

    @Suppress("MissingPermission")
    private fun downloadHere(status: TextView) {
        val lm = getSystemService(android.location.LocationManager::class.java)
        val loc = try {
            listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
                .mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (_: SecurityException) { null }
        if (loc == null) {
            Toast.makeText(this, "Posizione non ancora disponibile: avvia l'app per qualche secondo e riprova.", Toast.LENGTH_LONG).show()
            return
        }
        downloading = true
        render()
        val lang = prefs.lang
        val name = "Zona di %.3f, %.3f".format(java.util.Locale.US, loc.latitude, loc.longitude)
        Thread {
            val result = try {
                val n = WikiRepo.Offline.download(this, loc.latitude, loc.longitude, lang, name) { done, total ->
                    runOnUiThread { status.text = "Scaricati $done di $total…" }
                }
                "Fatto: $n posti disponibili offline."
            } catch (e: Exception) {
                "Scaricamento non riuscito. Controlla la connessione e riprova."
            }
            runOnUiThread {
                downloading = false
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                render()
            }
        }.start()
    }

    // ----- Crediti e privacy -----

    private fun creditsCard() {
        val card = card("Crediti e privacy", null)
        card.addView(label("Testi da Wikipedia, con licenza CC BY-SA 4.0: tocca un posto per aprire la voce originale " +
            "con i suoi autori. Le foto vengono da Wikimedia Commons, ognuna con la propria licenza indicata sulla voce. " +
            "Mappe © OpenStreetMap contributors (ODbL).\n\n" +
            "I tuoi dati restano sul telefono: a Wikipedia arrivano solo le coordinate, senza sapere chi sei.",
            14f, C.MUTED))
        val row = hbox().apply { setPadding(0, dp(12), 0, 0) }
        row.addView(pillButton("Privacy", C.PRIMARY_SOFT, C.PRIMARY, true, small = true) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse(OnboardingActivity.PRIVACY_URL)))
        }, wrap().apply { rightMargin = dp(8) })
        row.addView(pillButton("Rivedi l'introduzione", Color.TRANSPARENT, C.PRIMARY, true, small = true) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        })
        card.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, matchWidth())
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { null }
        if (version != null) card.addView(label("Versione $version", 12f, C.MUTED).apply { setPadding(0, dp(12), 0, 0) })
    }

    // ----- Visti di recente -----

    private fun historyCard() {
        val list = prefs.history
        if (list.isEmpty()) return
        val card = card("Visti di recente", null)
        list.take(15).forEachIndexed { i, s ->
            if (i > 0) divider(card)
            val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.savedAt))
            card.addView(label(s.title, 16f, C.INK, bold = true))
            card.addView(label(time, 12f, C.MUTED))
            val row = hbox().apply { setPadding(0, dp(8), 0, 0) }
            row.addView(pillButton("Portami", C.PRIMARY, Color.WHITE, true, small = true) { navigateTo(s.lat, s.lon) },
                wrap().apply { rightMargin = dp(8) })
            row.addView(pillButton("Leggi", C.PRIMARY_SOFT, C.PRIMARY, true, small = true) {
                open(Intent(Intent.ACTION_VIEW, Uri.parse(s.url)))
            }, wrap().apply { rightMargin = dp(8) })
            row.addView(pillButton("Salva", Color.TRANSPARENT, C.PRIMARY, true, small = true) {
                Toast.makeText(this, if (prefs.addSaved(s.copy(savedAt = System.currentTimeMillis())))
                    "Salvato" else "Era già salvato", Toast.LENGTH_SHORT).show()
                render()
            })
            card.addView(row)
        }
        divider(card)
        card.addView(pillButton("Svuota l'elenco", Color.TRANSPARENT, C.MUTED, true, small = true) {
            prefs.clearHistory(); render()
        })
    }

    private fun navigateTo(lat: Double, lon: Double) {
        val mode = prefs.modePref ?: Mode.CAR
        open(
            Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$lat,$lon&mode=${mode.mapsMode}"))
                .setPackage(PoiService.MAPS_PACKAGE),
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon"))
        )
    }

    // ----- Luoghi salvati -----

    private fun savedCard() {
        val saved = prefs.saved
        val card = card("Luoghi salvati", if (saved.isEmpty()) null else "${saved.size}")
        if (saved.isEmpty()) {
            card.addView(label("Tocca \"Salva\" su una notifica per ritrovare qui un posto da visitare con calma.", 14f, C.MUTED))
            return
        }
        saved.forEachIndexed { i, s ->
            if (i > 0) divider(card)
            card.addView(label(s.title, 17f, C.INK, bold = true).apply { setPadding(0, dp(4), 0, 0) })
            val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(s.savedAt))
            card.addView(label("Salvato il $date", 13f, C.MUTED))
            val row = hbox().apply { setPadding(0, dp(10), 0, dp(4)) }
            row.addView(pillButton("Portami", C.PRIMARY, Color.WHITE, true, small = true) {
                navigateTo(s.lat, s.lon)
            }, wrap().apply { rightMargin = dp(8) })
            if (s.url.isNotBlank()) {
                row.addView(pillButton("Leggi", C.PRIMARY_SOFT, C.PRIMARY, true, small = true) {
                    open(Intent(Intent.ACTION_VIEW, Uri.parse(s.url)))
                }, wrap().apply { rightMargin = dp(8) })
            }
            row.addView(pillButton("Rimuovi", Color.TRANSPARENT, C.MUTED, true, small = true) {
                prefs.removeSaved(s.id); render()
            })
            card.addView(row)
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

    private fun open(vararg intents: Intent) {
        for (i in intents) {
            try { startActivity(i); return } catch (_: ActivityNotFoundException) {}
        }
        Toast.makeText(this, "Nessuna app per aprirlo", Toast.LENGTH_SHORT).show()
    }

    // ---------- Mattoncini grafici ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun vbox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun hbox() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun wrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun matchWidth() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(0f, 1.15f)
    }

    private fun fieldLabel(text: String) = label(text, 13f, C.MUTED, bold = true).apply { setPadding(0, dp(14), 0, dp(8)) }

    /** Una scheda bianca con titolo; restituisce il contenitore dove aggiungere il contenuto. */
    private fun card(title: String, badge: String?): LinearLayout {
        val c = vbox().apply {
            background = rounded(C.CARD, 20, C.LINE)
            setPadding(dp(18), dp(16), dp(18), dp(18))
            elevation = dp(1).toFloat()
        }
        val head = hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(10)) }
        head.addView(label(title, 19f, C.INK, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (badge != null) head.addView(label(badge, 13f, C.MUTED))
        c.addView(head, matchWidth())
        content.addView(c, matchWidth().apply { setMargins(dp(14), dp(14), dp(14), 0) })
        return c
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(C.LINE) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(10); bottomMargin = dp(10) })
    }

    private fun pillButton(text: String, fill: Int, textColor: Int, enabled: Boolean, small: Boolean = false, onClick: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = if (small) 14f else 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(textColor)
            minHeight = dp(if (small) 40 else 54)
            setPadding(dp(if (small) 16 else 20), dp(8), dp(if (small) 16 else 20), dp(8))
            background = RippleDrawable(ColorStateList.valueOf(0x22000000), rounded(fill, 50), rounded(Color.BLACK, 50))
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.5f
            isClickable = true
            setOnClickListener { if (enabled) onClick() }
        }

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        minHeight = dp(42)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
        isClickable = true
        setOnClickListener { onClick() }
        styleChip(this, selected)
    }

    private fun styleChip(v: TextView, selected: Boolean) {
        v.background = if (selected) rounded(C.PRIMARY, 50) else rounded(Color.WHITE, 50, C.LINE)
        v.setTextColor(if (selected) Color.WHITE else C.INK)
        v.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun switchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        val texts = vbox()
        texts.addView(label(title, 16f, C.INK, bold = true))
        texts.addView(label(subtitle, 13f, C.MUTED).apply { setPadding(0, dp(2), dp(12), 0) })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        row.addView(Switch(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList(states, intArrayOf(C.PRIMARY, 0xFFF1F1F1.toInt()))
            trackTintList = ColorStateList(states, intArrayOf(0x8812343B.toInt(), 0xFFBDBDBD.toInt()))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        })
        return row
    }

    private fun seek(max: Int, progress: Int, onChange: (Int) -> Unit) = SeekBar(this).apply {
        this.max = max
        this.progress = progress
        progressTintList = ColorStateList.valueOf(C.PRIMARY)
        thumbTintList = ColorStateList.valueOf(C.PRIMARY)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    // ---------- Schermo intero (sotto la barra di stato) ----------

    @Suppress("DEPRECATION")
    private fun goEdgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = C.BG
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    @Suppress("DEPRECATION")
    private fun systemBarInsets(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.systemBars()).let { it.top to it.bottom }
        } else {
            insets.systemWindowInsetTop to insets.systemWindowInsetBottom
        }
}
