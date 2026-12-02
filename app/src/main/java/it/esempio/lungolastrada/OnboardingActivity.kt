package it.esempio.lungolastrada

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Introduzione al primo avvio: cosa fa l'app, perché chiede la posizione sempre,
 * e cosa succede ai dati (restano sul telefono). Richiesta da Google per i permessi sensibili.
 */
class OnboardingActivity : Activity() {

    companion object {
        const val PRIVACY_URL = "https://github.com/mat97rix/LungoLaStrada/blob/main/PRIVACY.md"
        private val PRIMARY = 0xFF12343B.toInt()
        private val ACCENT = 0xFFE8A33D.toInt()
    }

    private class Page(val step: String, val title: String, val body: String)

    private val pages = listOf(
        Page("1 di 3", "Scopri cosa c'è intorno a te",
            "Point of Interest ti avvisa quando passi vicino a qualcosa di interessante (una chiesa, un castello, " +
                "un museo, un panorama) e te lo racconta in poche frasi, anche a voce.\n\n" +
                "Funziona a piedi, in bici e in auto: capisce da solo come ti muovi e ti dice se il posto è " +
                "alla tua destra o alla tua sinistra."),
        Page("2 di 3", "Perché serve la posizione \"sempre\"",
            "Per avvisarti mentre cammini con il telefono in tasca o mentre guidi con Google Maps aperto, " +
                "l'app deve conoscere la tua posizione anche quando non è sullo schermo.\n\n" +
                "La usa solo mentre è attiva: lo vedi dalla notifica fissa \"Point of Interest\", " +
                "e puoi fermarla in qualsiasi momento."),
        Page("3 di 3", "I tuoi dati restano sul telefono",
            "• Nessun account, nessuna pubblicità, nessun tracciamento.\n" +
                "• Per trovare i posti vicini l'app invia a Wikipedia solo le coordinate, senza sapere chi sei.\n" +
                "• Luoghi salvati, diario e impostazioni restano nella memoria del telefono.\n" +
                "• I testi vengono da Wikipedia (licenza CC BY-SA 4.0), le mappe da OpenStreetMap.\n\n" +
                "Alla guida: l'app parla da sola e in auto non mostra pulsanti. Non toccare il telefono mentre guidi."),
    )

    private var index = 0
    private lateinit var root: LinearLayout
    private var topInset = 0
    private var bottomInset = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(PRIMARY) }
        val scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(PRIMARY); addView(root) }
        setContentView(scroll)
        @Suppress("DEPRECATION")
        window.statusBarColor = PRIMARY
        @Suppress("DEPRECATION")
        window.navigationBarColor = PRIMARY
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val (t, b) = bars(insets)
            if (t != topInset || b != bottomInset) { topInset = t; bottomInset = b; render() }
            insets
        }
        render()
    }

    @Suppress("DEPRECATION")
    private fun bars(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).let { it.top to it.bottom }
            } else {
                insets.systemWindowInsetTop to insets.systemWindowInsetBottom
            }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (index > 0) { index--; render() } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun render() {
        root.removeAllViews()
        root.setPadding(dp(28), topInset + dp(48), dp(28), bottomInset + dp(28))
        val p = pages[index]

        root.addView(TextView(this).apply {
            text = p.step; textSize = 14f; setTextColor(ACCENT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        root.addView(TextView(this).apply {
            text = p.title; textSize = 30f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(10), 0, dp(18))
        })
        root.addView(TextView(this).apply {
            text = p.body; textSize = 17f; setTextColor(0xE6FFFFFF.toInt()); setLineSpacing(0f, 1.25f)
        })
        if (index == pages.lastIndex) {
            root.addView(TextView(this).apply {
                text = "Leggi l'informativa sulla privacy completa"
                textSize = 15f; setTextColor(ACCENT); setPadding(0, dp(18), 0, dp(8))
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                setOnClickListener {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) } catch (_: Exception) {}
                }
            })
        }

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val dots = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, dp(16)) }
        pages.indices.forEach { i ->
            dots.addView(View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(if (i == index) ACCENT else 0x55FFFFFF)
                }
            }, LinearLayout.LayoutParams(dp(if (i == index) 22 else 8), dp(8)).apply { marginEnd = dp(6) })
        }
        root.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(TextView(this).apply {
            text = if (index == pages.lastIndex) "Inizia" else "Avanti"
            textSize = 17f; setTextColor(0xFF1C2B2F.toInt()); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            minHeight = dp(54)
            background = GradientDrawable().apply { cornerRadius = dp(27).toFloat(); setColor(ACCENT) }
            setOnClickListener {
                if (index < pages.lastIndex) { index++; render() } else finishOnboarding()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun finishOnboarding() {
        Prefs(this).onboarded = true
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
