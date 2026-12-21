package com.danik.helper

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.danik.helper.control.PhoneActions

object SoundHelper {
    private val main = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var appCtx: Context? = null

    fun signalFindPhone(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        main.post {
            stopSignal()
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val r = RingtoneManager.getRingtone(app, uri)
                if (r != null) {
                    r.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    ringtone = r
                    r.play()
                }
                PhoneActions.torch(app, true)
                PhoneActions.toast(app, "Даник подаёт сигнал 5 секунд! Ищи телефон 📣🔦")

                try {
                    val vib: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                        (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    }
                    if (Build.VERSION.SDK_INT >= 26) {
                        vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500), -1))
                    }
                } catch (_: Exception) {}

                main.postDelayed({ stopSignal() }, 5200L)
            } catch (e: Exception) {
                PhoneActions.toast(app, "Не удалось подать звуковой сигнал 😕")
            }
        }
    }

    fun stopSignal() {
        try { ringtone?.stop() } catch (_: Exception) {}
        ringtone = null
        try { appCtx?.let { PhoneActions.torch(it, false) } } catch (_: Exception) {}
    }
}
