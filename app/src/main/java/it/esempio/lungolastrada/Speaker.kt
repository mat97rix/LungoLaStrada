package it.esempio.lungolastrada

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Sintesi vocale del telefono, con la voce e la velocità scelte nell'app.
 * Mentre parla abbassa il volume delle altre app (la voce di Google Maps, la musica).
 * Tutti i metodi vanno chiamati dal thread principale.
 */
class Speaker(context: Context, private val prefs: Prefs, private val onIdle: () -> Unit) : TextToSpeech.OnInitListener {

    companion object {
        /** Voci installate per una lingua, dalla più naturale alla meno. */
        fun voicesFor(tts: TextToSpeech, lang: String): List<Voice> {
            val all = try { tts.voices } catch (_: Exception) { null } ?: return emptyList()
            return all
                .filter { it.locale.language == lang }
                .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                .sortedWith(
                    compareByDescending<Voice> { it.quality }
                        .thenBy { it.isNetworkConnectionRequired }
                        .thenBy { it.name }
                )
        }

        /** La voce scelta dall'utente, oppure la migliore disponibile. */
        fun chosenVoice(tts: TextToSpeech, lang: String, name: String?): Voice? {
            val list = voicesFor(tts, lang)
            return list.firstOrNull { it.name == name } ?: list.firstOrNull()
        }

        fun apply(tts: TextToSpeech, prefs: Prefs, lang: String) {
            val v = chosenVoice(tts, lang, prefs.voiceName)
            if (v != null) {
                tts.setVoice(v)
            } else {
                val r = tts.setLanguage(Locale.forLanguageTag(lang))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.getDefault())
                }
            }
            tts.setSpeechRate(prefs.speechRate)
            tts.setPitch(1.0f)
        }
    }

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

    private var waitToken = 0

    /**
     * Parla appena possibile: se è in corso una telefonata o un'indicazione di un navigatore
     * (per esempio "alla rotonda prendi la seconda uscita"), aspetta che finisca.
     */
    fun speak(text: String, lang: String) {
        if (failed) { onIdle(); return }
        if (!ready) { pending = text to lang; return }
        val token = ++waitToken
        speakWhenQuiet(text, lang, token, attempts = 0)
    }

    private fun speakWhenQuiet(text: String, lang: String, token: Int, attempts: Int) {
        if (token != waitToken) return // nel frattempo è arrivato un annuncio più recente
        if (othersTalking()) {
            if (attempts >= 60) { onIdle(); return } // dopo circa 90 secondi rinuncia
            main.postDelayed({ speakWhenQuiet(text, lang, token, attempts + 1) }, 1_500)
            return
        }
        speakNow(text, lang)
    }

    private fun othersTalking(): Boolean {
        val mode = am.mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE) return true
        if (ready && tts.isSpeaking) return false // siamo noi: QUEUE_FLUSH sostituisce
        return try {
            am.activePlaybackConfigurations.any {
                it.audioAttributes.usage == AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE ||
                    it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun speakNow(text: String, lang: String) {
        apply(tts, prefs, lang)
        am.requestAudioFocus(focus)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "poi-${System.nanoTime()}")
    }

    fun stop() {
        waitToken++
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
