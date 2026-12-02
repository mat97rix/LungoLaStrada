package it.esempio.lungolastrada

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

/** Mappa (OpenStreetMap) con i posti visti di recente e quelli salvati. */
class MapActivity : Activity() {

    private lateinit var map: MapView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }

        val prefs = Prefs(this)
        map = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            minZoomLevel = 4.0
        }

        val teal = 0xFF12343B.toInt()
        val amber = 0xFFE8A33D.toInt()
        val seenIcon = pin(teal)
        val savedIcon = pin(amber)
        val points = ArrayList<GeoPoint>()

        prefs.history.forEach { s ->
            val gp = GeoPoint(s.lat, s.lon)
            points += gp
            map.overlays.add(Marker(map).apply {
                position = gp
                title = s.title
                snippet = "Visto di recente"
                icon = seenIcon
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            })
        }
        prefs.saved.forEach { s ->
            val gp = GeoPoint(s.lat, s.lon)
            points += gp
            map.overlays.add(Marker(map).apply {
                position = gp
                title = s.title
                snippet = "Salvato"
                icon = savedIcon
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            })
        }

        val frame = FrameLayout(this)
        frame.addView(map, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Barra in alto: titolo, legenda e chiudi
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(teal)
        }
        bar.addView(TextView(this).apply {
            text = "←  I tuoi luoghi"
            textSize = 18f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(TextView(this).apply {
            text = "● visti   ● salvati"
            textSize = 13f; setTextColor(Color.WHITE)
        })
        frame.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (points.isEmpty()) {
            frame.addView(TextView(this).apply {
                text = "Qui compariranno i posti che l'app ti segnala e quelli che salvi."
                textSize = 15f; setTextColor(0xFF1C2B2F.toInt()); gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16).toFloat() }
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                .apply { setMargins(dp(24), 0, dp(24), 0) })
        }

        // Crediti obbligatori di OpenStreetMap
        frame.addView(TextView(this).apply {
            text = "© OpenStreetMap contributors"
            textSize = 11f; setTextColor(0xFF333333.toInt())
            setBackgroundColor(0xCCFFFFFF.toInt())
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(4), dp(4)) })

        setContentView(frame)
        @Suppress("DEPRECATION")
        window.statusBarColor = teal

        frame.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val top = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).top
            } else {
                insets.systemWindowInsetTop
            }
            bar.setPadding(dp(16), top + dp(12), dp(16), dp(12))
            insets
        }
        bar.setPadding(dp(16), dp(12), dp(16), dp(12))

        // Inquadra tutti i punti
        map.post {
            when {
                points.size == 1 -> { map.controller.setZoom(16.0); map.controller.setCenter(points[0]) }
                points.size > 1 -> map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points).increaseByScale(1.3f), false)
                else -> { map.controller.setZoom(6.0); map.controller.setCenter(GeoPoint(42.5, 12.5)) }
            }
        }
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { map.onPause(); super.onPause() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Segnaposto colorato disegnato dall'icona dell'app. */
    private fun pin(color: Int): Drawable {
        val size = dp(34)
        val d = resources.getDrawable(R.drawable.ic_stat_poi, theme).mutate()
        d.setTint(color)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, size, size)
        d.draw(c)
        return BitmapDrawable(resources, bmp)
    }
}
