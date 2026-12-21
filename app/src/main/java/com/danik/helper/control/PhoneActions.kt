package com.danik.helper.control

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import com.danik.helper.MainActivity
import java.io.File
import java.util.Locale

object PhoneActions {
    @Volatile
    private var torchOn: Boolean = false

    private val appAliases: List<Triple<List<String>, List<String>, String?>> = listOf(
        Triple(listOf("youtube", "ютуб", "ютюб", "you tube", "ютубчик"), listOf("com.google.android.youtube"), "https://www.youtube.com"),
        Triple(listOf("telegram", "телеграм", "телеграмм", "тг", "телега", "tgram"), listOf("org.telegram.messenger", "org.telegram.plus", "org.thunderdog.challegram"), "https://telegram.org"),
        Triple(listOf("вк", "вконтакте", "vk", "vkontakte"), listOf("com.vkontakte.android"), "https://vk.com"),
        Triple(listOf("whatsapp", "ватсап", "вотсап", "вотсапп", "ватсапп"), listOf("com.whatsapp"), null),
        Triple(listOf("tiktok", "тикток", "тик ток"), listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), "https://www.tiktok.com"),
        Triple(listOf("instagram", "инстаграм", "инстаграмм", "инста"), listOf("com.instagram.android"), "https://www.instagram.com"),
        Triple(listOf("chrome", "хром", "браузер", "browser", "гугл хром"), listOf("com.android.chrome", "com.yandex.browser", "com.android.browser"), "https://www.google.com"),
        Triple(listOf("spotify", "спотифай", "спотифай"), listOf("com.spotify.music"), null),
        Triple(listOf("карты", "maps", "навигатор", "google maps"), listOf("com.google.android.apps.maps", "ru.yandex.yandexmaps"), null),
        Triple(listOf("яндекс", "yandex"), listOf("ru.yandex.searchplugin", "com.yandex.browser"), "https://ya.ru"),
        Triple(listOf("одноклассники", "ок"), listOf("ru.ok.android"), null),
        Triple(listOf("discord", "дискорд"), listOf("com.discord"), null),
        Triple(listOf("steam", "стим"), listOf("com.valvesoftware.android.steam.community"), null),
        Triple(listOf("почта", "gmail", "гмаил", "джимейл"), listOf("com.google.android.gm"), null),
        Triple(listOf("калькулятор", "calculator"), listOf("com.google.android.calculator", "com.android.calculator2", "com.sec.android.app.popupcalculator"), null),
        Triple(listOf("часы", "будильник приложение", "clock", "alarm app"), listOf("com.google.android.deskclock", "com.android.deskclock"), null),
        Triple(listOf("музыка", "music", "яндекс музыка", "яндекс музыки"), listOf("ru.yandex.music", "com.google.android.apps.youtube.music", "com.spotify.music"), null)
    )

    private fun cleanQuery(raw: String): String {
        var q = raw.trim().lowercase(Locale.getDefault())
        val prefixes = listOf("приложение ", "приложения ", "app ")
        for (p in prefixes) if (q.startsWith(p)) q = q.removePrefix(p).trim()
        return q.trim(' ', '.', ',', '!', '?', '\'', '"', '«', '»')
    }

    fun openApp(ctx: Context, rawQuery: String): Pair<Boolean, String> {
        val q = cleanQuery(rawQuery)
        if (q.isEmpty()) return Pair(false, "Не понял, какое приложение открыть 🙂")

        // Direct system screens / camera / gallery / own file explorer
        when {
            q in listOf("настройки", "settings", "телефон") -> {
                return openSettingsAction(ctx, Settings.ACTION_SETTINGS, "Открываю настройки телефона ⚙️")
            }
            q in listOf("камера", "camera", "сфоткай", "фотоаппарат") -> {
                try {
                    ctx.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return Pair(true, "Открываю камеру! 📷")
                } catch (_: Exception) {}
            }
            q in listOf("галерея", "фото", "картинки", "галерею", "photos", "gallery") -> {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return Pair(true, "Открываю галерею с фотками! 🖼")
                } catch (_: Exception) {}
            }
            q in listOf("файлы", "загрузки", "проводник", "папки") -> {
                openOwnFilesTab(ctx)
                return Pair(true, "Открыл файлы Даника! 📂")
            }
        }

        // Alias packages first
        val pm = ctx.packageManager
        for ((keys, pkgs, web) in appAliases) {
            if (keys.any { k -> q == k || (k.length >= 4 && q.contains(k)) }) {
                for (pkg in pkgs) {
                    val launch = try { pm.getLaunchIntentForPackage(pkg) } catch (_: Exception) { null }
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        try {
                            ctx.startActivity(launch)
                            return Pair(true, "Открываю ${labelForPkg(ctx, pkg)}! 🚀")
                        } catch (_: Exception) {}
                    }
                }
                if (web != null && q.contains("youtube") || (keys.first() == "youtube" && q == "ютуб")) {
                    // Only fallback to web if app wasn't installed
                }
            }
        }

        // General scan of launcher apps by visible label (Russian & English labels)
        try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = pm.queryIntentActivities(intent, 0)
            var bestPkg: String? = null
            var bestLabel = ""
            var bestScore = -1
            for (ri in list) {
                val pkg = ri.activityInfo?.packageName ?: continue
                val label = ri.loadLabel(pm)?.toString() ?: continue
                val l = label.lowercase(Locale.getDefault()).trim()
                var score = -1
                if (l == q) score = 100
                else if (l.startsWith(q)) score = 85 - (l.length - q.length).coerceAtMost(20)
                else if (l.contains(q) && q.length >= 2) score = 65 - (l.length - q.length).coerceAtMost(20)
                else if (q.contains(l) && l.length >= 3) score = 55
                if (score > bestScore) {
                    bestScore = score
                    bestPkg = pkg
                    bestLabel = label
                }
            }
            if (bestPkg != null && bestScore >= 50) {
                val launch = pm.getLaunchIntentForPackage(bestPkg)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(launch)
                    return Pair(true, "Открываю $bestLabel! 🚀")
                }
            }
        } catch (e: Exception) {
            return Pair(false, "Не удалось запустить приложение: ${e.localizedMessage}")
        }

        // Web fallback for YouTube / sites when app isn't installed
        for ((keys, _, web) in appAliases) {
            if (web != null && keys.any { q == it || (it.length >= 4 && q.contains(it)) }) {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return Pair(true, "Приложение не нашёл, открыл сайт в браузере! 🌐")
                } catch (_: Exception) {}
            }
        }

        return Pair(false, "Не нашёл «$q» среди установленных приложений 😕 Скажи другое название или поищи в Google Play («поиск в плей маркете $q»).")
    }

    private fun labelForPkg(ctx: Context, pkg: String): String {
        return try {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    fun openOwnFilesTab(ctx: Context) {
        try {
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("open_files_tab", true)
            ctx.startActivity(i)
        } catch (_: Exception) {}
    }

    fun openSettingsAction(ctx: Context, action: String, msg: String): Pair<Boolean, String> {
        return try {
            ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Pair(true, msg)
        } catch (_: Exception) {
            Pair(false, "Не получилось открыть этот раздел настроек 😕")
        }
    }

    fun openUrl(ctx: Context, url: String): Boolean {
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openPlayStoreSearch(ctx: Context, query: String): Pair<Boolean, String> {
        return try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(query))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            Pair(true, "Открыл поиск в Google Play: «$query» 🛍")
        } catch (_: Exception) {
            openUrl(ctx, "https://play.google.com/store/search?q=" + Uri.encode(query))
            Pair(true, "Открыл поиск Google Play в браузере 🌐")
        }
    }

    fun volume(ctx: Context, direction: Int): String {
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            if (direction == AudioManager.ADJUST_RAISE) "Сделал громче! 🔊" else "Сделал тише! 🔉"
        } catch (e: Exception) {
            "Не получилось изменить громкость 😕"
        }
    }

    fun torch(ctx: Context, explicitOn: Boolean? = null): String {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            var id: String? = null
            for (camId in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(camId)
                if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                    id = camId
                    break
                }
            }
            if (id == null) return "На этом телефоне я не нашёл вспышку 😕"
            val newState = explicitOn ?: !torchOn
            cm.setTorchMode(id, newState)
            torchOn = newState
            if (newState) "Фонарик включён! Свет у нас в руках! 🔦" else "Фонарик выключен 🔦"
        } catch (e: Exception) {
            "Фонарик сейчас недоступен (${e.localizedMessage})"
        }
    }

    fun pressHome(ctx: Context): String {
        val svc = DanikAccessibilityService.instance
        return if (svc != null) {
            svc.goHome(); "Возвращаю на домашний экран! 🏠"
        } else {
            noA11yHint()
        }
    }

    fun pressBack(ctx: Context): String {
        val svc = DanikAccessibilityService.instance
        return if (svc != null) {
            svc.goBack(); "Нажал «Назад» ◀️"
        } else {
            noA11yHint()
        }
    }

    fun pressRecents(ctx: Context): String {
        val svc = DanikAccessibilityService.instance
        return if (svc != null) {
            svc.recents(); "Открыл недавние приложения 📱"
        } else noA11yHint()
    }

    fun openNotifications(ctx: Context): String {
        val svc = DanikAccessibilityService.instance
        return if (svc != null) {
            svc.notifications(); "Опустил шторку уведомлений 🔔"
        } else noA11yHint()
    }

    fun lockScreen(ctx: Context): String {
        val svc = DanikAccessibilityService.instance
        return if (svc != null && Build.VERSION.SDK_INT >= 28) {
            svc.lockScreen(); "Блокирую экран! 🔒 Спокойной ночи, до скорого 👋"
        } else if (Build.VERSION.SDK_INT < 28) {
            "Блокировка экрана через Даника работает на Android 9 и новее 📱"
        } else noA11yHint()
    }

    fun takeScreenshot(ctx: Context, onDone: ((String) -> Unit)? = null): String {
        val svc = DanikAccessibilityService.instance
        if (svc == null) return noA11yHint()
        return if (Build.VERSION.SDK_INT >= 30) {
            svc.captureScreenToGallery { ok, msg ->
                onDone?.invoke(msg)
            }
            "Делаю скриншот! 📸"
        } else {
            "Для скриншотов без root через спец. возможности нужен Android 11+."
        }
    }

    fun clickOnScreen(ctx: Context, label: String): String {
        val svc = DanikAccessibilityService.instance ?: return noA11yHint()
        val ok = svc.clickByText(label)
        return if (ok) "Нажал на «$label»! 👆" else "Пока не вижу «$label» на экране. Открой нужное окно или приложение, чтобы кнопка была видна 🙂"
    }

    fun typeOnScreen(ctx: Context, text: String): String {
        val svc = DanikAccessibilityService.instance ?: return noA11yHint()
        val ok = svc.typeIntoField(text)
        return if (ok) "Вставил текст в поле на экране! ⌨️" else "Не нашёл активное поле ввода на экране. Сначала нажми на поле для текста, а потом позови меня 🙂"
    }

    fun scrollScreen(ctx: Context, down: Boolean): String {
        val svc = DanikAccessibilityService.instance ?: return noA11yHint()
        val ok = svc.scrollPage(down)
        return if (ok) (if (down) "Листаю вниз! 👇" else "Листаю вверх! 👆") else "Не удалось прокрутить этот экран 😕"
    }

    fun readScreen(ctx: Context): String {
        val svc = DanikAccessibilityService.instance ?: return ""
        return try { svc.readVisibleText() } catch (_: Exception) { "" }
    }

    fun noA11yHint(): String {
        return "Чтобы я нажимал кнопки, делал скриншоты и листал экран без root, включи меня в «Спец. возможностях» 📲 Открой вкладку «Телефон» → кнопка «Включить в настройках спец. возможностей» (в списке выбери Helper Danik / Даник)."
    }

    fun setBrightness(ctx: Context, percent: Int): String {
        val pct = percent.coerceIn(1, 100)
        return try {
            if (Settings.System.canWrite(ctx)) {
                Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (pct * 255 / 100).coerceIn(10, 255))
                "Поставил яркость экрана $pct% ☀️"
            } else {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "Дай разрешение «Изменение настроек системы» для Helper Danik — и я смогу менять яркость сам! ☀️"
            }
        } catch (e: Exception) {
            "Не получилось изменить яркость 😕"
        }
    }

    fun setAlarm(ctx: Context, hour: Int, minute: Int): Pair<Boolean, String> {
        return try {
            val h = hour.coerceIn(0, 23)
            val m = minute.coerceIn(0, 59)
            val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, h)
                putExtra(AlarmClock.EXTRA_MINUTES, m)
                putExtra(AlarmClock.EXTRA_MESSAGE, "Будильник от Даника 😴")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(i)
            Pair(true, "Ставлю будильник на %02d:%02d! Заспишь точно ⏰".format(h, m))
        } catch (_: Exception) {
            Pair(false, "Не нашёл приложение «Часы» для будильника 😕")
        }
    }

    fun batteryInfo(ctx: Context): String {
        return try {
            val i = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            if (level < 0 || scale <= 0) return "Сейчас не вижу данные батареи 🤷"
            val pct = (level * 100) / scale
            val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val charging = plugged > 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val mood = when {
                pct <= 15 -> "Нам пора на розетку! 😰"
                pct <= 35 -> "Ещё немного подзарядиться не помешает 😉"
                pct >= 90 -> "Полон сил, как я! ⚡"
                else -> "Живём и играем! 😎"
            }
            val chargeText = if (charging) "Идёт зарядка ⚡" else "От батарейки"
            "Батарея: $pct% • $chargeText. $mood"
        } catch (e: Exception) {
            "Не смог узнать заряд батареи."
        }
    }

    fun storageInfo(): String {
        return try {
            val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
            val freeBytes = stat.availableBlocksLong * stat.blockSizeLong
            val totalBytes = stat.totalBytes
            "Во внутренней памяти свободно ${formatSize(freeBytes)} из ${formatSize(totalBytes)} 📦"
        } catch (_: Exception) {
            "Не смог узнать свободное место."
        }
    }

    fun allFilesAllowed(): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else true
    }

    fun listFilesSummary(alias: String): String {
        val root = Environment.getExternalStorageDirectory()
        val key = alias.lowercase(Locale.getDefault()).trim()
        val dir = when {
            key.contains("загруз") || key.contains("download") || key == "файлы" || key.isBlank() -> File(root, "Download")
            key.contains("документ") || key.contains("document") -> File(root, "Documents")
            key.contains("dcim") || key.contains("камер") -> File(root, "DCIM")
            key.contains("картин") || key.contains("фото") || key.contains("picture") -> File(root, "Pictures")
            key.contains("музык") || key.contains("music") -> File(root, "Music")
            key.contains("видео") || key.contains("movie") -> File(root, "Movies")
            key.startsWith("/") -> File(key)
            else -> File(root, alias)
        }
        val title = dir.name.takeIf { it.isNotBlank() } ?: "sdcard"
        if (!dir.exists()) return "Папка «$title» не найдена на телефоне 🤔"
        if (!dir.canRead()) return "Нет доступа к чтению папки «$title». Дай разрешение «Доступ ко всем файлам» во вкладке «Файлы» 📂"

        val children = dir.listFiles()?.sortedWith(
            compareByDescending<File> { it.isDirectory }.thenByDescending { it.lastModified() }
        ) ?: return "Не удалось прочитать папку «$title». Проверь разрешение «Все файлы» 📂"

        if (children.isEmpty()) return "Папка «$title» пока пустая 🫧"

        val sb = StringBuilder()
        sb.append("📂 Папка «$title» — объектов: ${children.size}:\n")
        for (f in children.take(22)) {
            if (f.isDirectory) {
                val cnt = f.listFiles()?.size ?: 0
                sb.append("📁 ").append(f.name).append(" (").append(cnt).append(" внутри)\n")
            } else {
                sb.append(fileEmoji(f.name)).append(" ").append(f.name)
                    .append(" — ").append(formatSize(f.length())).append("\n")
            }
        }
        if (children.size > 22) sb.append("…и ещё ${children.size - 22} объектов")
        return sb.toString().trim()
    }

    fun fileEmoji(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.getDefault())
        return when (ext) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic" -> "🖼"
            "mp4", "mkv", "avi", "mov", "webm" -> "🎬"
            "mp3", "wav", "ogg", "m4a", "flac" -> "🎵"
            "pdf" -> "📕"
            "doc", "docx", "txt", "rtf", "md" -> "📄"
            "xls", "xlsx", "csv" -> "📊"
            "zip", "rar", "7z", "tar", "gz" -> "📦"
            "apk" -> "🤖"
            else -> "📄"
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "—"
        val kb = 1024.0
        return when {
            bytes < kb -> "$bytes Б"
            bytes < kb * kb -> String.format(Locale.getDefault(), "%.1f КБ", bytes / kb)
            bytes < kb * kb * kb -> String.format(Locale.getDefault(), "%.1f МБ", bytes / (kb * kb))
            else -> String.format(Locale.getDefault(), "%.2f ГБ", bytes / (kb * kb * kb))
        }
    }

    fun launchPackage(ctx: Context, pkg: String): Boolean {
        return try {
            val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun addCalendarEvent(ctx: Context): Pair<Boolean, String> {
        return try {
            val i = Intent(Intent.ACTION_INSERT).apply {
                data = android.provider.CalendarContract.Events.CONTENT_URI
                putExtra(android.provider.CalendarContract.Events.TITLE, "План от Даника")
                putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, System.currentTimeMillis() + 3600_000L)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(i)
            Pair(true, "Открыл календарь — добавь детали и сохрани! 📅")
        } catch (_: Exception) {
            Pair(false, "Приложение «Календарь» не найдено на телефоне 😕")
        }
    }

    fun deviceInfo(ctx: Context): String {
        return try {
            val model = "${Build.MANUFACTURER} ${Build.MODEL}".replaceFirstChar { it.uppercaseChar() }
            val androidVer = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
            val dm = ctx.resources.displayMetrics
            val b = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = b?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val sc = b?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (lvl >= 0 && sc > 0) (lvl * 100 / sc) else -1
            val temp = (b?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1) / 10f
            val batLine = if (pct >= 0) {
                "🔋 Батарея: $pct%" + (if (temp > 0) " • Температура: ${String.format(Locale.getDefault(), "%.1f", temp)}°C" else "")
            } else "🔋 Батарея: данные скрыты"

            "📱 Модель: $model\n" +
                    "🤖 Система: $androidVer\n" +
                    "🧠 Оперативная память: свободно ${formatSize(mi.availMem)} (всего ${formatSize(mi.totalMem)})\n" +
                    "💾 Хранилище: свободно ${formatSize(stat.availableBytes)} из ${formatSize(stat.totalBytes)}\n" +
                    "📺 Экран: ${dm.widthPixels}×${dm.heightPixels} пикс. (${dm.densityDpi} dpi)\n" +
                    batLine
        } catch (e: Exception) {
            "Не получилось собрать данные устройства: ${e.localizedMessage}"
        }
    }

    fun toast(ctx: Context, msg: String) {
        try {
            Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {}
    }
}
