package it.esempio.lungolastrada

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.text.DateFormat
import java.util.Date

/**
 * Mappa dei tuoi luoghi: punti blu = visti, punti ambra = salvati.
 * Tocchi un punto (o una scheda in basso) e la mappa ci vola sopra, con "Portami" e "Leggi".
 * Mappa vettoriale MapLibre con lo stile gratuito di OpenFreeMap (dati OpenStreetMap).
 */
class MapActivity : Activity() {

    companion object {
        private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
        private val INK = 0xFF1C2B2F.toInt()
        private val MUTED = 0xFF5F6D70.toInt()
        private val TEAL = 0xFF12343B.toInt()
        private val TEAL_SOFT = 0xFFE3ECEC.toInt()
        private val AMBER = 0xFFE8A33D.toInt()
        private val BLUE = 0xFF2F80ED.toInt()
    }

    private class Item(val s: Prefs.Saved, val saved: Boolean) {
        val key get() = s.id.toString()
    }

    private lateinit var prefs: Prefs
    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null

    private var all = listOf<Item>()
    private var filter = 0 // 0 = tutti, 1 = visti, 2 = salvati
    private var selectedKey: String? = null

    private lateinit var chipsRow: LinearLayout
    private lateinit var cardsRow: LinearLayout
    private lateinit var cardsScroll: HorizontalScrollView
    private lateinit var topBar: LinearLayout
    private lateinit var bottomPanel: LinearLayout
    private lateinit var empty: TextView
    private val cardViews = HashMap<String, View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        prefs = Prefs(this)
        loadItems()

        mapView = MapView(this)
        mapView.onCreate(savedInstanceState)

        val frame = FrameLayout(this)
        frame.addView(mapView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Barra in alto: indietro + filtri
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(roundButton("←") { finish() }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
        chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topBar.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipsRow)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        frame.addView(topBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Pannello in basso: schede scorrevoli dei posti
        bottomPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cardsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), 0, dp(12), 0) }
        cardsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(cardsRow)
        }
        bottomPanel.addView(cardsScroll)
        frame.addView(bottomPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        empty = TextView(this).apply {
            text = "Qui compariranno i posti che l'app ti segnala e quelli che salvi."
            textSize = 15f; setTextColor(INK); gravity = Gravity.CENTER
            background = rounded(Color.WHITE, 18)
            elevation = dp(4).toFloat()
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        frame.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { setMargins(dp(28), 0, dp(28), 0) })

        setContentView(frame)
        goEdgeToEdge()
        frame.setOnApplyWindowInsetsListener { _, insets ->
            val (top, bottom) = bars(insets)
            topBar.setPadding(dp(12), top + dp(10), dp(12), dp(10))
            bottomPanel.setPadding(0, dp(10), 0, bottom + dp(14))
            insets
        }
        topBar.setPadding(dp(12), dp(10), dp(12), dp(10))
        bottomPanel.setPadding(0, dp(10), 0, dp(14))

        renderChips()
        renderCards()

        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.isCompassEnabled = true
            m.uiSettings.isRotateGesturesEnabled = true
            m.setStyle(Style.Builder().fromUri(STYLE_URL)) { st ->
                style = st
                addLayers(st)
                updateMapData()
                fitAll(animate = false)
            }
            m.addOnMapClickListener { latLng ->
                val p = m.projection.toScreenLocation(latLng)
                val f = m.queryRenderedFeatures(p, "seen-dots", "saved-dots").firstOrNull()
                val key = f?.getStringProperty("key")
                if (key != null) { select(key, fromMap = true); true } else false
            }
        }
    }

    // ---------- Dati ----------

    private fun loadItems() {
        val saved = prefs.saved.map { Item(it, true) }
        val savedIds = saved.map { it.s.id }.toSet()
        val seen = prefs.history.filter { it.id !in savedIds }.map { Item(it, false) }
        all = saved + seen
    }

    private fun visible(): List<Item> = when (filter) {
        1 -> all.filter { !it.saved }
        2 -> all.filter { it.saved }
        else -> all
    }

    // ---------- Mappa ----------

    private fun addLayers(st: Style) {
        st.addSource(GeoJsonSource("me"))
        st.addSource(GeoJsonSource("seen"))
        st.addSource(GeoJsonSource("saved"))
        st.addSource(GeoJsonSource("selected"))

        st.addLayer(CircleLayer("me-halo", "me").withProperties(
            PropertyFactory.circleRadius(16f), PropertyFactory.circleColor(BLUE), PropertyFactory.circleOpacity(0.18f)))
        st.addLayer(CircleLayer("me-dot", "me").withProperties(
            PropertyFactory.circleRadius(7f), PropertyFactory.circleColor(BLUE),
            PropertyFactory.circleStrokeWidth(2.5f), PropertyFactory.circleStrokeColor(Color.WHITE)))

        st.addLayer(CircleLayer("selected-halo", "selected").withProperties(
            PropertyFactory.circleRadius(20f), PropertyFactory.circleColor(TEAL), PropertyFactory.circleOpacity(0.2f)))

        st.addLayer(CircleLayer("seen-dots", "seen").withProperties(
            PropertyFactory.circleRadius(8f), PropertyFactory.circleColor(TEAL),
            PropertyFactory.circleStrokeWidth(2.5f), PropertyFactory.circleStrokeColor(Color.WHITE)))
        st.addLayer(CircleLayer("saved-dots", "saved").withProperties(
            PropertyFactory.circleRadius(9f), PropertyFactory.circleColor(AMBER),
            PropertyFactory.circleStrokeWidth(2.5f), PropertyFactory.circleStrokeColor(Color.WHITE)))
    }

    private fun feature(lat: Double, lon: Double, key: String): Feature =
        Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply { addStringProperty("key", key) }

    private fun updateMapData() {
        val st = style ?: return
        val items = visible()
        st.getSourceAs<GeoJsonSource>("seen")?.setGeoJson(
            FeatureCollection.fromFeatures(items.filter { !it.saved }.map { feature(it.s.lat, it.s.lon, it.key) }))
        st.getSourceAs<GeoJsonSource>("saved")?.setGeoJson(
            FeatureCollection.fromFeatures(items.filter { it.saved }.map { feature(it.s.lat, it.s.lon, it.key) }))
        val sel = all.firstOrNull { it.key == selectedKey }
        st.getSourceAs<GeoJsonSource>("selected")?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(sel?.let { feature(it.s.lat, it.s.lon, it.key) })))
        val me = myLocation()
        st.getSourceAs<GeoJsonSource>("me")?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(me?.let { feature(it.latitude, it.longitude, "me") })))
    }

    private fun myLocation(): LatLng? {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = getSystemService(LocationManager::class.java)
        val loc = try {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (_: SecurityException) { null }
        return loc?.let { LatLng(it.latitude, it.longitude) }
    }

    private fun fitAll(animate: Boolean) {
        val m = map ?: return
        val points = visible().map { LatLng(it.s.lat, it.s.lon) }
        val update = when {
            points.size >= 2 -> CameraUpdateFactory.newLatLngBounds(
                LatLngBounds.Builder().includes(points).build(), dp(48), dp(140), dp(48), dp(230))
            points.size == 1 -> CameraUpdateFactory.newLatLngZoom(points[0], 15.0)
            else -> {
                val me = myLocation()
                if (me != null) CameraUpdateFactory.newLatLngZoom(me, 13.0)
                else CameraUpdateFactory.newLatLngZoom(LatLng(42.5, 12.5), 5.0)
            }
        }
        if (animate) m.easeCamera(update, 600) else m.moveCamera(update)
    }

    private fun select(key: String, fromMap: Boolean) {
        val item = all.firstOrNull { it.key == key } ?: return
        selectedKey = key
        updateMapData()
        renderCards()
        map?.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(item.s.lat, item.s.lon),
            maxOf(map?.cameraPosition?.zoom ?: 15.0, 15.0)), 500)
        if (fromMap) cardViews[key]?.let { v -> cardsScroll.post { cardsScroll.smoothScrollTo(maxOf(0, v.left - dp(12)), 0) } }
    }

    // ---------- Interfaccia ----------

    private fun renderChips() {
        chipsRow.removeAllViews()
        val seen = all.count { !it.saved }
        val saved = all.count { it.saved }
        listOf("Tutti ${all.size}", "Visti $seen", "Salvati $saved").forEachIndexed { i, label ->
            chipsRow.addView(TextView(this).apply {
                text = label
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                elevation = dp(3).toFloat()
                val on = filter == i
                background = rounded(if (on) TEAL else Color.WHITE, 50)
                setTextColor(if (on) Color.WHITE else INK)
                setOnClickListener {
                    filter = i
                    selectedKey = null
                    renderChips(); renderCards(); updateMapData(); fitAll(animate = true)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { rightMargin = dp(8); topMargin = dp(2); bottomMargin = dp(6) })
        }
    }

    private fun renderCards() {
        cardsRow.removeAllViews()
        cardViews.clear()
        val items = visible()
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        bottomPanel.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        items.forEach { item ->
            val selected = item.key == selectedKey
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.WHITE, 20, if (selected) TEAL else null)
                elevation = dp(if (selected) 8 else 4).toFloat()
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener { select(item.key, fromMap = false) }
            }
            val tag = TextView(this).apply {
                text = if (item.saved) "★ Salvato" else "Visto il ${fmt.format(Date(item.s.savedAt))}"
                textSize = 12f
                setTextColor(if (item.saved) 0xFFB7791F.toInt() else MUTED)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            card.addView(tag)
            card.addView(TextView(this).apply {
                text = item.s.title
                textSize = 17f; setTextColor(INK)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(4), 0, dp(10))
            })
            val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.addView(smallButton("Portami", TEAL, Color.WHITE) { navigate(item.s) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
            if (item.s.url.isNotBlank()) {
                buttons.addView(smallButton("Leggi", TEAL_SOFT, TEAL) { open(Intent(Intent.ACTION_VIEW, Uri.parse(item.s.url))) })
            }
            card.addView(buttons)
            cardsRow.addView(card, LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(10); topMargin = dp(6); bottomMargin = dp(10)
            })
            cardViews[item.key] = card
        }
    }

    private fun navigate(s: Prefs.Saved) {
        val mode = prefs.modePref ?: Mode.CAR
        open(
            Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${s.lat},${s.lon}&mode=${mode.mapsMode}"))
                .setPackage(PoiService.MAPS_PACKAGE),
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:${s.lat},${s.lon}?q=${s.lat},${s.lon}"))
        )
    }

    private fun open(vararg intents: Intent) {
        for (i in intents) {
            try { startActivity(i); return } catch (_: ActivityNotFoundException) {}
        }
        Toast.makeText(this, "Nessuna app per aprirlo", Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(2), stroke)
    }

    private fun roundButton(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 20f; setTextColor(INK); gravity = Gravity.CENTER
        background = rounded(Color.WHITE, 22)
        elevation = dp(3).toFloat()
        setOnClickListener { onClick() }
    }

    private fun smallButton(text: String, fill: Int, textColor: Int, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f; setTextColor(textColor); gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minHeight = dp(38)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        background = rounded(fill, 50)
        setOnClickListener { onClick() }
    }

    @Suppress("DEPRECATION")
    private fun goEdgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    @Suppress("DEPRECATION")
    private fun bars(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.systemBars()).let { it.top to it.bottom }
        } else {
            insets.systemWindowInsetTop to insets.systemWindowInsetBottom
        }

    // ---------- Ciclo di vita della mappa ----------

    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() { mapView.onPause(); super.onPause() }
    override fun onStop() { mapView.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() { mapView.onDestroy(); super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); mapView.onSaveInstanceState(outState) }
}
