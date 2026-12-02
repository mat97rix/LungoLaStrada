package it.esempio.lungolastrada

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Avvio dell'app. Registra un "raccoglitore di errori": se l'app si chiude per un errore,
 * salva sul telefono un rapporto tecnico (senza dati personali né posizione).
 * Al prossimo avvio l'utente può scegliere di inviarlo o di cancellarlo: nulla parte da solo.
 */
class PoiApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                CrashReport.save(this, thread, error)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}

object CrashReport {
    private fun file(ctx: Context) = File(ctx.filesDir, "ultimo_errore.txt")

    fun save(ctx: Context, thread: Thread, error: Throwable) {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val version = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        } catch (_: Exception) { "?" }
        val text = buildString {
            appendLine("Point of Interest $version")
            appendLine("Data: " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(sw.toString().take(12_000))
        }
        file(ctx).writeText(text)
    }

    fun pending(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.readText()

    fun clear(ctx: Context) { file(ctx).delete() }
}
