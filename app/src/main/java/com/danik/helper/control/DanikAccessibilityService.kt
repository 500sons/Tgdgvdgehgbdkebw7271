package com.danik.helper.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DanikAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun notifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun quickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    fun lockScreen(): Boolean =
        Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)

    fun clickByText(query: String): Boolean {
        val q = query.trim().lowercase(Locale.getDefault())
        if (q.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        val found = findNodeWithText(root, q)
        if (found != null) {
            var cur: AccessibilityNodeInfo? = found
            for (i in 0 until 6) {
                if (cur == null) break
                if (cur.isClickable) {
                    val ok = cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (ok) return true
                }
                cur = cur.parent
            }
            if (found.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }

    private fun findNodeWithText(node: AccessibilityNodeInfo?, q: String): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.packageName?.toString() == packageName) return null
        val t = node.text?.toString()?.lowercase(Locale.getDefault())
        val d = node.contentDescription?.toString()?.lowercase(Locale.getDefault())
        if ((t != null && t.contains(q)) || (d != null && d.contains(q))) return node
        val count = try { node.childCount } catch (_: Exception) { 0 }
        for (i in 0 until count) {
            val child = try { node.getChild(i) } catch (_: Exception) { null }
            val res = findNodeWithText(child, q)
            if (res != null) return res
        }
        return null
    }

    fun typeIntoField(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = try { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (_: Exception) { null }
        val target = focused ?: findFirstEditable(root)
        if (target == null) return false
        try { target.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (_: Exception) {}
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return ok
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        val count = try { node.childCount } catch (_: Exception) { 0 }
        for (i in 0 until count) {
            val res = findFirstEditable(try { node.getChild(i) } catch (_: Exception) { null })
            if (res != null) return res
        }
        return null
    }

    fun scrollPage(down: Boolean): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val startY = if (down) dm.heightPixels * 0.72f else dm.heightPixels * 0.32f
        val endY = if (down) dm.heightPixels * 0.28f else dm.heightPixels * 0.74f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 380L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun readVisibleText(): String {
        val root = rootInActiveWindow ?: return ""
        val out = LinkedHashSet<String>()
        collectText(root, out, 90)
        return out.joinToString("\n").take(2600)
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: MutableSet<String>, limit: Int) {
        if (node == null || out.size >= limit) return
        if (node.packageName?.toString() == packageName) return
        val t = node.text?.toString()?.trim()
        if (!t.isNullOrEmpty() && t.length <= 300) out.add(t)
        val d = node.contentDescription?.toString()?.trim()
        if (!d.isNullOrEmpty() && d.length <= 120) out.add(d)
        val count = try { node.childCount } catch (_: Exception) { 0 }
        for (i in 0 until count) {
            if (out.size >= limit) break
            collectText(try { node.getChild(i) } catch (_: Exception) { null }, out, limit)
        }
    }

    fun captureScreenToGallery(onResult: (Boolean, String) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        if (Build.VERSION.SDK_INT < 30) {
            onResult(false, "Скриншот через спец. возможности работает на Android 11 и новее.")
            return
        }
        try {
            val executor = ContextCompat.getMainExecutor(this)
            takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    Thread {
                        try {
                            val hb = screenshot.hardwareBuffer
                            val wrapped = Bitmap.wrapHardwareBuffer(hb, screenshot.colorSpace)
                            val bmp = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                            hb.close()
                            if (bmp == null) {
                                main.post { onResult(false, "Не получилось обработать скриншот 😔") }
                                return@Thread
                            }
                            val savedMsg = saveBitmapToGallery(bmp)
                            main.post { onResult(true, savedMsg) }
                        } catch (e: Exception) {
                            main.post { onResult(false, "Ошибка сохранения скриншота: ${e.localizedMessage}") }
                        }
                    }.start()
                }

                override fun onFailure(errorCode: Int) {
                    main.post {
                        onResult(
                            false,
                            "Система не дала сделать скриншот (код $errorCode). На экране может быть защита от снимков."
                        )
                    }
                }
            })
        } catch (e: Exception) {
            onResult(false, "Скриншот недоступен: ${e.localizedMessage}")
        }
    }

    private fun saveBitmapToGallery(bmp: Bitmap): String {
        val app = applicationContext
        if (Build.VERSION.SDK_INT >= 29) {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val name = "Danik_$stamp.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Danik")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = app.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 92, out) }
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                return "Скриншот сохранён в Галерею → Pictures/Danik! 📸"
            }
        }
        val dir = app.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: app.filesDir
        val file = File(dir, "Danik_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return "Скриншот сохранён: ${file.absolutePath} 📸"
    }

    companion object {
        @Volatile
        var instance: DanikAccessibilityService? = null
            private set

        fun isEnabled(ctx: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { it.contains(ctx.packageName) }
        }
    }
}
