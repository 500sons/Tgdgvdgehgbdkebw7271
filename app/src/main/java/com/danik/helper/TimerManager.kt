package com.danik.helper

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat

object TimerManager {
    const val CHANNEL_ID = "danik_timer_channel"

    @Volatile
    var remainingSeconds: Long = 0L
        private set

    @Volatile
    var isRunning: Boolean = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var tickRunnable: Runnable? = null

    fun start(ctx: Context, seconds: Long, label: String = "Таймер от Даника", onChange: (() -> Unit)? = null) {
        cancel()
        if (seconds <= 0) return
        isRunning = true
        remainingSeconds = seconds
        val appCtx = ctx.applicationContext

        val runnable = object : Runnable {
            override fun run() {
                remainingSeconds--
                onChange?.invoke()
                if (remainingSeconds <= 0) {
                    isRunning = false
                    remainingSeconds = 0L
                    onChange?.invoke()
                    fireDone(appCtx, label)
                } else {
                    handler.postDelayed(this, 1000L)
                }
            }
        }
        tickRunnable = runnable
        handler.postDelayed(runnable, 1000L)
    }

    fun cancel() {
        tickRunnable?.let { handler.removeCallbacks(it) }
        tickRunnable = null
        isRunning = false
        remainingSeconds = 0L
    }

    private fun fireDone(ctx: Context, label: String) {
        try {
            val openApp = Intent(ctx, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                ctx, 77, openApp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val isReminder = label.startsWith("Напоминание:")
            val title = if (isReminder) "Даник напоминает! 💛" else "Даник: время вышло! ⏱"
            val body = if (isReminder) label.removePrefix("Напоминание:").trim() else label
            val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_danik)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.notify(903, notif)

            try {
                val vib: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                    (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (Build.VERSION.SDK_INT >= 26) {
                    vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1))
                }
            } catch (_: Exception) {}
        } catch (_: Exception) {}
    }
}
