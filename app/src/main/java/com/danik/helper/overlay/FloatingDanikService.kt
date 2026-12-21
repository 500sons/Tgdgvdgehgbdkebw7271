package com.danik.helper.overlay

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.danik.helper.ChatMessage
import com.danik.helper.DanikApp
import com.danik.helper.DanikPrefs
import com.danik.helper.MainActivity
import com.danik.helper.R
import com.danik.helper.ai.DanikEngine
import com.danik.helper.control.PhoneActions
import com.danik.helper.view.DanikView
import kotlin.math.abs

class FloatingDanikService : Service() {

    companion object {
        const val CHANNEL_ID = "danik_overlay_channel"
        const val NOTIF_ID = 101

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private lateinit var prefs: DanikPrefs
    private lateinit var engine: DanikEngine
    private lateinit var uiContext: Context
    private lateinit var wm: WindowManager

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleDanik: DanikView? = null
    private var bubbleAdded = false

    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelDanik: DanikView? = null
    private var overlayReply: TextView? = null
    private var overlaySub: TextView? = null
    private var replyScroll: ScrollView? = null
    private var panelAdded = false

    private val main = Handler(Looper.getMainLooper())
    private var stopping = false

    private val engineListener = object : DanikEngine.Listener {
        override fun onMessagesChanged() {
            updatePanelText()
        }

        override fun onDanikVisual(mode: DanikView.Mode, title: String, subtitle: String) {
            bubbleDanik?.setMode(mode)
            panelDanik?.setMode(mode)
            overlaySub?.text = if (mode == DanikView.Mode.DANCE) "Танцую поверх приложений! 🕺" else subtitle
            updatePanelText()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as DanikApp
        prefs = app.prefs
        engine = app.engine
        uiContext = android.view.ContextThemeWrapper(this, R.style.Theme_Danik_Overlay)
        wm = getSystemService(WindowManager::class.java)
        isRunning = true

        startForegroundSafe()
        engine.addListener(engineListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Settings.canDrawOverlays(this)) {
            if (bubbleView == null || !bubbleAdded) {
                addBubble()
                engine.marchFor(2500L)
            } else {
                prefs.overlayEnabled = true
            }
        } else {
            prefs.overlayEnabled = false
            stopSelf()
        }
        sendStateBroadcast(isRunning && bubbleAdded)
        return START_STICKY
    }

    private fun startForegroundSafe() {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(this, 11, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Даник рядом с тобой 🫧")
            .setContentText("Пузырь поверх приложений работает. Нажми ✕ на пузыре, чтобы скрыть.")
            .setSmallIcon(R.drawable.ic_stat_danik)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIF_ID,
                    notif,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Exception) {
            try { startForeground(NOTIF_ID, notif) } catch (_: Exception) {}
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun screenW(): Int = resources.displayMetrics.widthPixels
    private fun screenH(): Int = resources.displayMetrics.heightPixels

    private fun addBubble() {
        try {
            closePanelInternal()
            if (bubbleView != null && bubbleAdded) return

            val root = LayoutInflater.from(uiContext).inflate(R.layout.overlay_bubble, null)
            bubbleView = root
            val card = root.findViewById<View>(R.id.bubbleCard)
            bubbleDanik = root.findViewById(R.id.bubbleDanik)
            bubbleDanik?.setMode(engine.computeMode())

            // Bubble size from settings
            val scale = when (prefs.bubbleSize) {
                0 -> 0.82f
                2 -> 1.2f
                else -> 1.0f
            }
            val lp = card.layoutParams
            lp.width = (88 * scale * resources.displayMetrics.density).toInt()
            lp.height = (108 * scale * resources.displayMetrics.density).toInt()
            card.layoutParams = lp

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (screenW() - (135 * scale * resources.displayMetrics.density).toInt()).coerceAtLeast(0)
                y = (screenH() * 0.40f).toInt().coerceIn(dp(40), (screenH() - dp(240)).coerceAtLeast(dp(40)))
            }
            bubbleParams = params

            card.setOnTouchListener(object : View.OnTouchListener {
                private var startX = 0
                private var startY = 0
                private var rawX = 0f
                private var rawY = 0f
                private var moved = false

                override fun onTouch(v: View, event: MotionEvent): Boolean {
                    val p = bubbleParams ?: return false
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            startX = p.x
                            startY = p.y
                            rawX = event.rawX
                            rawY = event.rawY
                            moved = false
                            return true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = event.rawX - rawX
                            val dy = event.rawY - rawY
                            if (abs(dx) > dp(7) || abs(dy) > dp(7)) moved = true
                            if (moved) {
                                p.x = (startX + dx).toInt().coerceIn(0, (screenW() - card.width).coerceAtLeast(0))
                                p.y = (startY + dy).toInt().coerceIn(dp(20), (screenH() - card.height - dp(40)).coerceAtLeast(dp(20)))
                                try { wm.updateViewLayout(root, p) } catch (_: Exception) {}
                            }
                            return true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            if (!moved && event.actionMasked == MotionEvent.ACTION_UP) {
                                if (panelAdded) closePanelInternal() else openPanel()
                            }
                            return true
                        }
                    }
                    return false
                }
            })

            root.findViewById<View>(R.id.btnBubbleClose).setOnClickListener {
                hideEverything()
            }

            wm.addView(root, params)
            bubbleAdded = true
        } catch (e: Exception) {
            PhoneActions.toast(this, "Не удалось показать пузырь: проверь разрешение «Поверх приложений»")
            prefs.overlayEnabled = false
            stopSelf()
        }
    }

    private fun openPanel() {
        try {
            if (panelAdded) return
            var view = panelView
            if (view == null) {
                view = LayoutInflater.from(uiContext).inflate(R.layout.overlay_panel, null)
                panelView = view
            }

            panelDanik = view.findViewById(R.id.panelDanik)
            panelDanik?.setMode(engine.computeMode())
            overlayReply = view.findViewById(R.id.txtOverlayReply)
            overlaySub = view.findViewById(R.id.txtOverlaySub)
            val scroll = view.findViewById<View>(R.id.txtOverlayReply).parent as? ScrollView
            replyScroll = scroll

            view.findViewById<View>(R.id.btnPanelClose).setOnClickListener { hideEverything() }
            view.findViewById<View>(R.id.btnPanelDance).setOnClickListener { engine.send("Станцуй!") }
            view.findViewById<View>(R.id.panelDanik).setOnClickListener { closePanelInternal() }
            view.findViewById<View>(R.id.btnOvHome).setOnClickListener { PhoneActions.toast(this, PhoneActions.pressHome(this)) }
            view.findViewById<View>(R.id.btnOvBack).setOnClickListener { PhoneActions.toast(this, PhoneActions.pressBack(this)) }
            view.findViewById<View>(R.id.btnOvApp).setOnClickListener {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }

            val edit = view.findViewById<EditText>(R.id.editOverlayInput)
            val doSend = {
                val txt = edit.text?.toString()?.trim().orEmpty()
                if (txt.isNotEmpty()) {
                    edit.setText("")
                    engine.send(txt)
                }
            }
            view.findViewById<View>(R.id.btnOverlaySend).setOnClickListener { doSend() }
            edit.setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_SEND || (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                    doSend()
                    true
                } else false
            }

            val panelWidth = minOf(dp(320), screenW() - dp(24))
            val lp = view.layoutParams
            if (lp != null) {
                lp.width = panelWidth
                view.layoutParams = lp
            }

            val params = WindowManager.LayoutParams(
                panelWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                val sw = screenW()
                val sh = screenH()
                x = ((sw - panelWidth) / 2).coerceIn(dp(10), (sw - panelWidth - dp(10)).coerceAtLeast(dp(10)))
                y = if ((bubbleParams?.y ?: 0) > sh * 0.45f) {
                    ((bubbleParams?.y ?: dp(200)) - dp(360)).coerceAtLeast(dp(24))
                } else {
                    ((bubbleParams?.y ?: 0) + dp(110)).coerceAtMost((sh - dp(340)).coerceAtLeast(dp(24)))
                }
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
            panelParams = params
            wm.addView(view, params)
            panelAdded = true
            updatePanelText()
        } catch (e: Exception) {
            PhoneActions.toast(this, "Не удалось открыть окошко Даника")
        }
    }

    private fun updatePanelText() {
        val txt = overlayReply ?: return
        txt.text = engine.lastDanikText()
        replyScroll?.post { replyScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun closePanelInternal() {
        val v = panelView ?: return
        if (panelAdded) {
            try { wm.removeView(v) } catch (_: Exception) {}
        }
        panelAdded = false
    }

    fun hideEverything() {
        stopping = true
        prefs.overlayEnabled = false
        teardownViews()
        isRunning = false
        sendStateBroadcast(false)
        try { stopForeground(true) } catch (_: Exception) {}
        stopSelf()
    }

    private fun teardownViews() {
        closePanelInternal()
        bubbleView?.let {
            try { if (bubbleAdded) wm.removeView(it) } catch (_: Exception) {}
        }
        bubbleView = null
        bubbleDanik = null
        bubbleAdded = false
        panelView = null
        overlayReply = null
        overlaySub = null
        replyScroll = null
    }

    private fun sendStateBroadcast(running: Boolean) {
        try {
            val i = Intent(DanikPrefs.ACTION_OVERLAY_CHANGED).setPackage(packageName)
            i.putExtra("running", running)
            sendBroadcast(i)
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        teardownViews()
        try { engine.removeListener(engineListener) } catch (_: Exception) {}
        isRunning = false
        if (stopping) prefs.overlayEnabled = false
        sendStateBroadcast(bubbleAdded)
        super.onDestroy()
    }
}
