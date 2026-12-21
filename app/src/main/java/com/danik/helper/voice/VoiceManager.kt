package com.danik.helper.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.danik.helper.DanikPrefs
import java.util.Locale

class VoiceManager(
    ctx: Context,
    private val prefs: DanikPrefs,
    private val onSpeaking: (Boolean) -> Unit
) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var isSpeakingNow: Boolean = false
        private set

    init {
        var created: TextToSpeech? = null
        created = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: created
                engine?.setLanguage(Locale("ru", "RU"))
                engine?.setPitch(1.12f)
                engine?.setSpeechRate(1.05f)
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeakingNow = true
                        main.post { onSpeaking(true) }
                    }

                    override fun onDone(utteranceId: String?) {
                        isSpeakingNow = false
                        main.post { onSpeaking(false) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isSpeakingNow = false
                        main.post { onSpeaking(false) }
                    }
                })
                ready = true
            }
        }
        tts = created
    }

    fun speak(text: String, force: Boolean = false) {
        if (!ready) return
        if (!force && !prefs.ttsEnabled) return
        val clean = cleanForSpeech(text)
        if (clean.isBlank()) return
        try {
            tts?.speak(clean.take(1400), TextToSpeech.QUEUE_FLUSH, null, "danik_" + System.currentTimeMillis())
        } catch (_: Exception) {}
    }

    fun stop() {
        try { tts?.stop() } catch (_: Exception) {}
        isSpeakingNow = false
    }

    fun shutdown() {
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
    }

    private fun cleanForSpeech(raw: String): String {
        // Remove emojis and music notes so TTS doesn't read emoji descriptions aloud
        val noEmoji = raw.replace(Regex("[\\uD83C-\\uDBFF][\\uDC00-\\uDFFF]|[\\u2600-\\u27BF]|♪|♫|♬|✦|➤"), " ")
        return noEmoji.replace(Regex("\\s+"), " ").trim()
    }
}
