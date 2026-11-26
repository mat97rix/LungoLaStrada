package it.esempio.lungolastrada

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Sintesi vocale del telefono. Mentre parla abbassa il volume delle altre app
 * (la voce di Google Maps, la musica) e poi lo riporta com'era.
 * Tutti i metodi vanno chiamati dal thread principale.
 */
class Speaker(context: Context, private val onIdle: () -> Unit) : TextToSpeech.OnInitListener {

    private val main = Handler(Looper.getMainLooper())
    private val am = context.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs)
        .build()

    private var ready = false
    private var failed = false
    private var pending: Pair<String, String>? = null
    private val tts = TextToSpeech(context.applicationContext, this)

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            failed = true
            pending = null
            onIdle()
            return
        }
        ready = true
        tts.setAudioAttributes(attrs)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { main.post { finished() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { main.post { finished() } }
        })
        pending?.let { (text, lang) -> speak(text, lang) }
        pending = null
    }

    fun speak(text: String, lang: String) {
        if (failed) { onIdle(); return }
        if (!ready) { pending = text to lang; return }
        val r = tts.setLanguage(Locale.forLanguageTag(lang))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.getDefault())
        }
        am.requestAudioFocus(focus)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "poi-${System.nanoTime()}")
    }

    fun stop() {
        if (ready) tts.stop()
        am.abandonAudioFocusRequest(focus)
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }

    private fun finished() {
        if (ready && tts.isSpeaking) return
        am.abandonAudioFocusRequest(focus)
        onIdle()
    }
}
