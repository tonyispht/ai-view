package app.aiview

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** The phone's own speech engine, restricted to voices that work without a connection. */
class Speaker(context: Context, private val onUnavailable: () -> Unit) {
    private var ready = false
    var failed = false
        private set
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) {
                fail()
                return@TextToSpeech
            }
            // Object names are English, so ask for an English voice.
            val language = engine.setLanguage(Locale.US)
            if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                fail()
                return@TextToSpeech
            }
            try {
                engine.voices
                    ?.filter { it.locale.language == "en" && !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
                    ?.sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country == "US" }
                        .thenByDescending { it.quality })
                    ?.firstOrNull()
                    ?.let { engine.voice = it }
            } catch (_: Exception) {
                // Some engines cannot list voices; their default voice is used.
            }
            ready = true
        }
    }

    private fun fail() {
        failed = true
        onUnavailable()
    }

    val idle get() = ready && tts?.isSpeaking == false

    fun say(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aiview")
    }

    fun stop() { if (ready) tts?.stop() }

    fun shutdown() { tts?.shutdown(); tts = null; ready = false }
}
