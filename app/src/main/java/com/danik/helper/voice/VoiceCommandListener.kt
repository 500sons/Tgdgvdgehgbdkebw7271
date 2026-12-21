package com.danik.helper.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

/**
 * Inline SpeechRecognizer that listens without leaving the current app (used by floating bubble mic).
 * Requires RECORD_AUDIO permission granted once in MainActivity.
 */
class VoiceCommandListener(
    private val ctx: Context,
    private val onState: (listening: Boolean, statusText: String) -> Unit,
    private val onText: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private val main = Handler(Looper.getMainLooper())
    private var active = false

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    fun start() {
        main.post { startInternal() }
    }

    private fun startInternal() {
        cancelInternal()
        if (!hasPermission()) {
            onState(false, "Нужен микрофон")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            onState(false, "Распознаватель речи недоступен на телефоне")
            return
        }
        try {
            val r = SpeechRecognizer.createSpeechRecognizer(ctx)
            recognizer = r
            active = true
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    active = true
                    onState(true, "Слушаю тебя! Говори команду… 🎙")
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    onState(false, "Слушаю тебя… 🤔")
                }

                override fun onError(error: Int) {
                    active = false
                    destroySoon()
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Не расслышал 😅 Нажми 🎙 и попробуй ещё раз"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет сети для распознавания речи 📡"
                        SpeechRecognizer.ERROR_AUDIO -> "Микрофон занят или недоступен 🎙"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на микрофон"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Голосовой движок занят — подожди секунду"
                        else -> "Не получилось распознать (код $error), попробуй ещё раз"
                    }
                    onState(false, msg)
                }

                override fun onResults(results: Bundle?) {
                    active = false
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = list?.firstOrNull()?.trim().orEmpty()
                    destroySoon()
                    if (text.isNotEmpty()) {
                        onState(false, "Команда принята! 🚀")
                        onText(text)
                    } else {
                        onState(false, "Ничего не услышал — попробуй ещё раз 🎙")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            onState(true, "Слушаю тебя! Говори… 🎙")
            r.startListening(intent)
        } catch (e: Exception) {
            active = false
            destroySoon()
            onState(false, "Голосовой ввод не запустился (${e.localizedMessage ?: ""})")
        }
    }

    fun cancel() {
        main.post { cancelInternal() }
    }

    private fun cancelInternal() {
        active = false
        try { recognizer?.cancel() } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
    }

    private fun destroySoon() {
        val r = recognizer ?: return
        recognizer = null
        main.postDelayed({ try { r.destroy() } catch (_: Exception) {} }, 250L)
    }
}
