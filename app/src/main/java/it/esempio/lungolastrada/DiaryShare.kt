package it.esempio.lungolastrada

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/**
 * Crea un'immagine "Oggi ho scoperto N luoghi" con l'elenco dei posti del giorno,
 * pronta da condividere su WhatsApp, Instagram e simili.
 */
object DiaryShare {

    /** Posti segnalati oggi (dal diario). */
    fun today(prefs: Prefs): List<Prefs.Saved> {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return prefs.history.filter { it.savedAt >= start }.sortedBy { it.savedAt }
    }

    fun share(ctx: Context, items: List<Prefs.Saved>) {
        val bmp = draw(items)
        val dir = File(ctx.cacheDir, "condivisi").apply { mkdirs() }
        val file = File(dir, "diario.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val n = items.size
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Oggi ho scoperto $n ${if (n == 1) "luogo" else "luoghi"} con Point of Interest")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Condividi il diario").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun draw(items: List<Prefs.Saved>): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF12343B.toInt())

        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Intestazione
        p.color = 0xFFE8A33D.toInt(); p.textSize = 40f; p.typeface = medium
        c.drawText(DateFormat.getDateInstance(DateFormat.FULL).format(Date()), 90f, 160f, p)
        p.color = Color.WHITE; p.textSize = 96f
        val n = items.size
        c.drawText("Oggi ho scoperto", 90f, 290f, p)
        p.color = 0xFFE8A33D.toInt()
        c.drawText("$n ${if (n == 1) "luogo" else "luoghi"}", 90f, 400f, p)

        // Elenco
        val time = DateFormat.getTimeInstance(DateFormat.SHORT)
        var y = 520f
        val shown = items.take(9)
        shown.forEach { s ->
            p.color = 0x33FFFFFF; c.drawRoundRect(RectF(90f, y - 52f, w - 90f, y + 34f), 24f, 24f, p)
            p.color = 0xFFE8A33D.toInt(); p.textSize = 30f; p.typeface = medium
            c.drawText(time.format(Date(s.savedAt)), 120f, y, p)
            p.color = Color.WHITE; p.textSize = 38f
            c.drawText(ellipsize(s.title, p, w - 360f), 270f, y, p)
            y += 100f
        }
        if (items.size > shown.size) {
            p.color = 0xB3FFFFFF.toInt(); p.textSize = 34f; p.typeface = Typeface.DEFAULT
            c.drawText("e altri ${items.size - shown.size}…", 120f, y, p)
        }

        // Piede
        p.color = 0xB3FFFFFF.toInt(); p.textSize = 32f; p.typeface = medium
        c.drawText("Point of Interest", 90f, h - 80f, p)
        p.textSize = 24f; p.typeface = Typeface.DEFAULT
        val credit = "Testi: Wikipedia, CC BY-SA 4.0"
        c.drawText(credit, w - 90f - p.measureText(credit), h - 80f, p)
        return bmp
    }

    private fun ellipsize(text: String, p: Paint, max: Float): String {
        if (p.measureText(text) <= max) return text
        var t = text
        while (t.isNotEmpty() && p.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }
}
