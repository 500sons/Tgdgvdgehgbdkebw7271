package com.danik.helper.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.danik.helper.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders Danik using the user's cropped frames:
 * - idle frames (idle_1..4) -> standing breathing & march/step cycle
 * - talk frames (talk_1..4) -> mouth-flapping talking animation
 * - dance frames (dance_1..4) -> energetic dancing with floating notes
 */
class DanikView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Mode { IDLE, WALK, TALK, DANCE, THINK }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1C000000 }
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x551B6EF3.toInt() }

    private var idleFrames: Array<Bitmap>? = null
    private var talkFrames: Array<Bitmap>? = null
    private var danceFrames: Array<Bitmap>? = null

    private var currentMode: Mode = Mode.IDLE
    private var modeStart = System.currentTimeMillis()
    private val talkSeq = intArrayOf(0, 1, 2, 3, 1, 3)
    private val marchSeq = intArrayOf(0, 2, 1, 2)

    private class Note(var xOff: Float, var yPos: Float, var speed: Float, var symbol: String, var color: Int)
    private val notes = ArrayList<Note>()
    private val noteColors = intArrayOf(0xFF1B6EF3.toInt(), 0xFF7C4DFF.toInt(), 0xFFEC4899.toInt(), 0xFF00A5C8.toInt())
    private val noteSymbols = arrayOf("♪", "♫", "♬", "✦")
    private var notesInit = false

    private val ticker = object : Runnable {
        override fun run() {
            if (isAttachedToWindow) {
                invalidate()
                postDelayed(this, if (currentMode == Mode.DANCE) 45L else 70L)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(ticker)
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun setMode(m: Mode) {
        if (currentMode != m) {
            currentMode = m
            modeStart = System.currentTimeMillis()
            invalidate()
        }
    }

    fun getMode(): Mode = currentMode

    private fun ensureBitmaps() {
        if (idleFrames == null) {
            val ids = intArrayOf(R.drawable.danik_idle_1, R.drawable.danik_idle_2, R.drawable.danik_idle_3, R.drawable.danik_idle_4)
            idleFrames = Array(4) { loadCached(ids[it]) }
        }
        if (talkFrames == null) {
            val ids = intArrayOf(R.drawable.danik_talk_1, R.drawable.danik_talk_2, R.drawable.danik_talk_3, R.drawable.danik_talk_4)
            talkFrames = Array(4) { loadCached(ids[it]) }
        }
        if (danceFrames == null) {
            val ids = intArrayOf(R.drawable.danik_dance_1, R.drawable.danik_dance_2, R.drawable.danik_dance_3, R.drawable.danik_dance_4)
            danceFrames = Array(4) { loadCached(ids[it]) }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        ensureBitmaps()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return

        val now = System.currentTimeMillis()
        val elapsed = now - modeStart

        val frames: Array<Bitmap>
        var idx = 0
        var dy = 0f
        var rot = 0f

        when (currentMode) {
            Mode.IDLE -> {
                frames = idleFrames!!
                idx = 0
                dy = (sin(now / 520.0) * (h * 0.014)).toFloat()
                rot = (sin(now / 1300.0) * 2.2).toFloat()
            }
            Mode.WALK -> {
                frames = idleFrames!!
                idx = marchSeq[((elapsed / 230).toInt()) % marchSeq.size]
                dy = -(abs(sin(elapsed / 230.0 * Math.PI)) * h * 0.035).toFloat()
                rot = (sin(elapsed / 230.0 * Math.PI) * 4.0).toFloat()
            }
            Mode.TALK -> {
                frames = talkFrames!!
                idx = talkSeq[((elapsed / 135).toInt()) % talkSeq.size]
                dy = -(abs(sin(elapsed / 135.0 * Math.PI)) * h * 0.022).toFloat()
            }
            Mode.DANCE -> {
                val period = danceFrameMs.coerceAtLeast(45L)
                frames = danceFrames!!
                idx = ((elapsed / period).toInt()) % 4
                dy = -(abs(sin(elapsed.toDouble() / (period * 1.5) * Math.PI)) * h * 0.075).toFloat()
                rot = (sin(elapsed.toDouble() / (period * 1.3)) * 7.5).toFloat()
            }
            Mode.THINK -> {
                frames = idleFrames!!
                idx = marchSeq[((elapsed / 520).toInt()) % marchSeq.size]
                dy = (sin(now / 600.0) * h * 0.012).toFloat()
            }
        }

        val bmp = frames[idx]
        val scale = min(w / 280f, h / 440f) * 0.98f
        val drawW = 280f * scale
        val drawH = 440f * scale
        val baseY = h - 5f + dy
        val cx = w / 2f

        // Soft shadow under feet (scales a bit when Danik hops higher)
        val hopFactor = if (dy < 0f) 1f - min(0.35f, -dy / (h * 0.25f)) else 1f
        val shadowHalf = drawW * 0.29f * hopFactor
        canvas.drawOval(RectF(cx - shadowHalf, h - 8f, cx + shadowHalf, h - 1f), shadowPaint)

        val dst = RectF(cx - drawW / 2f, baseY - drawH, cx + drawW / 2f, baseY)
        canvas.save()
        if (rot != 0f) canvas.rotate(rot, cx, baseY - drawH * 0.15f)
        canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), dst, paint)
        canvas.restore()

        // Floating musical notes and sparkles while dancing
        if (currentMode == Mode.DANCE) {
            if (!notesInit) {
                notesInit = true
                for (i in 0 until 8) {
                    notes.add(
                        Note(
                            ((i % 2) * 2 - 1) * (0.62f + (i * 0.07f)),
                            (i * 0.16f),
                            0.0014f + (i % 3) * 0.0004f,
                            noteSymbols[i % noteSymbols.size],
                            noteColors[i % noteColors.size]
                        )
                    )
                }
            }
            notePaint.textSize = h * 0.11f
            for (n in notes) {
                n.yPos -= 0.004f + n.speed * 3f
                if (n.yPos < -0.05f) n.yPos = 0.95f
                val nx = cx + n.xOff * drawW * 0.72f + sin(now / 300.0 + n.xOff * 5).toFloat() * 5f
                val ny = h - n.yPos * (h * 0.88f)
                val alpha = (255 * (1f - maxOf(0f, (0.32f - n.yPos) * 2.8f))).roundToInt().coerceIn(0, 255)
                notePaint.color = n.color
                notePaint.alpha = alpha
                canvas.drawText(n.symbol, nx, ny, notePaint)
            }
            notePaint.alpha = 255
        } else if (currentMode == Mode.THINK) {
            // Little thinking bubbles floating above Danik's head
            val baseX = cx + drawW * 0.28f
            val baseY2 = baseY - drawH * 0.86f
            for (i in 0..2) {
                val phase = ((now / 380 + i * 250) % 1200) / 1200f
                val bx = baseX + i * (h * 0.075f)
                val by = baseY2 - phase * (h * 0.12f)
                bubblePaint.alpha = (255 * (1f - phase)).toInt()
                canvas.drawCircle(bx, by, h * (0.022f + 0.012f * phase), bubblePaint)
            }
            bubblePaint.alpha = 255
        }
    }

    private fun loadCached(resId: Int): Bitmap {
        return cache[resId] ?: BitmapFactory.decodeResource(resources, resId).also { cache[resId] = it }
    }

    companion object {
        private val cache = HashMap<Int, Bitmap>()

        @Volatile
        var danceFrameMs: Long = 150L
    }
}
