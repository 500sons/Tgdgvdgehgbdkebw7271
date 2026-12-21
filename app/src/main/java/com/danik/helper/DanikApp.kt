package com.danik.helper

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.danik.helper.ai.DanikEngine
import com.danik.helper.overlay.FloatingDanikService
import com.danik.helper.voice.VoiceManager

class DanikApp : Application() {
    lateinit var prefs: DanikPrefs
        private set
    lateinit var voice: VoiceManager
        private set
    lateinit var engine: DanikEngine
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = DanikPrefs(this)
        applyDanceTempo()
        createChannels()
        voice = VoiceManager(this, prefs) {
            engine.onTtsSpeakingChanged(voice.isSpeakingNow)
        }
        engine = DanikEngine(this, prefs, voice)
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        val overlayCh = NotificationChannel(
            FloatingDanikService.CHANNEL_ID,
            "Плавающий Даник",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Служба плавающего помощника Даника поверх приложений"
            setShowBadge(false)
        }
        val timerCh = NotificationChannel(
            TimerManager.CHANNEL_ID,
            "Таймеры Даника",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Уведомления о завершении таймеров"
        }
        nm.createNotificationChannel(overlayCh)
        nm.createNotificationChannel(timerCh)
    }

    fun applyDanceTempo() {
        com.danik.helper.view.DanikView.danceFrameMs = when (prefs.danceTempo) {
            0 -> 240L
            2 -> 95L
            else -> 150L
        }
    }

    companion object {
        lateinit var instance: DanikApp
            private set
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = DanikPrefs(context)
            if (prefs.bootAutoStart && prefs.overlayEnabled && Settings.canDrawOverlays(context)) {
                try {
                    ContextCompat.startForegroundService(context, Intent(context, FloatingDanikService::class.java))
                } catch (_: Exception) {
                }
            }
        }
    }
}
