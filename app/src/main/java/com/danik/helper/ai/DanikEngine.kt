package com.danik.helper.ai

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.danik.helper.ChatMessage
import com.danik.helper.DanikPrefs
import com.danik.helper.LocalBrain
import com.danik.helper.TimerManager
import com.danik.helper.control.DanikAccessibilityService
import com.danik.helper.control.PhoneActions
import com.danik.helper.view.DanikView
import com.danik.helper.voice.VoiceManager
import okhttp3.Call
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class DanikEngine(
    ctx: Context,
    private val prefs: DanikPrefs,
    private val voice: VoiceManager
) {
    interface Listener {
        fun onMessagesChanged()
        fun onDanikVisual(mode: DanikView.Mode, title: String, subtitle: String)
    }

    private val appCtx = ctx.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newCachedThreadPool()
    private val aiClient = XkiroClient(prefs)

    val messages = ArrayList<ChatMessage>()
    private val aiHistory = ArrayList<Pair<String, String>>()
    private val listeners = CopyOnWriteArrayList<Listener>()

    private val genCounter = AtomicInteger(0)
    @Volatile private var activeCall: Call? = null

    private var danceUntilMs = 0L
    private var danceForever = false
    private var talkUntilMs = 0L
    private var walkUntilMs = 0L
    private var thinking = false
    private var streaming = false

    private var lastEmittedMode: DanikView.Mode? = null
    private var lastEmittedSub: String = ""

    private val tickRunnable = object : Runnable {
        override fun run() {
            emitVisualIfNeeded(force = false)
            main.postDelayed(this, 700L)
        }
    }

    init {
        messages.add(
            ChatMessage(
                text = "Йоу! Я Даник 😎 Твой личный помощник прямо в телефоне.\nСпроси меня о чём угодно, скажи «Станцуй» — зажгу на своих кадрах! Могу открывать приложения, смотреть файлы, ставить таймеры и управлять телефоном без root.",
                isUser = false
            )
        )
        main.postDelayed(tickRunnable, 700L)
    }

    fun addListener(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
        emitVisualIfNeeded(force = true)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    fun onTtsSpeakingChanged(speaking: Boolean) {
        main.post { emitVisualIfNeeded(force = true) }
    }

    fun lastDanikText(): String {
        for (i in messages.size - 1 downTo 0) {
            if (!messages[i].isUser) return messages[i].text
        }
        return "Я Даник 😎"
    }

    fun clearChat() {
        genCounter.incrementAndGet()
        try { activeCall?.cancel() } catch (_: Exception) {}
        thinking = false
        streaming = false
        messages.clear()
        aiHistory.clear()
        messages.add(ChatMessage(text = "Чат чистый! Я снова готов — я Даник, к твоим услугам! ✨", isUser = false))
        notifyMessages()
        emitVisualIfNeeded(force = true)
    }

    private fun notifyMessages() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { notifyMessages() }
            return
        }
        for (l in listeners) l.onMessagesChanged()
    }

    private var lastPartialNotify = 0L
    private fun notifyMessagesThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastPartialNotify >= 90L) {
            lastPartialNotify = now
            notifyMessages()
        }
    }

    fun computeMode(): DanikView.Mode {
        val now = System.currentTimeMillis()
        return when {
            danceForever || now < danceUntilMs -> DanikView.Mode.DANCE
            streaming -> DanikView.Mode.TALK
            voice.isSpeakingNow -> DanikView.Mode.TALK
            now < talkUntilMs -> DanikView.Mode.TALK
            now < walkUntilMs -> DanikView.Mode.WALK
            thinking -> DanikView.Mode.THINK
            else -> DanikView.Mode.IDLE
        }
    }

    private fun emitVisualIfNeeded(force: Boolean) {
        val mode = computeMode()
        val title: String
        var subtitle: String
        when (mode) {
            DanikView.Mode.DANCE -> {
                title = "Даник танцует! 🕺"
                subtitle = if (danceForever) "Бесконечный танец Даника! Скажи «Хватит танцевать», чтобы остановить 🔁"
                else "Оцени движения! Скажи «Хватит танцевать», чтобы остановить 😄"
            }
            DanikView.Mode.WALK -> {
                title = "Даник марширует 🚶"
                subtitle = "Раз-два, раз-два! Разминаем ножки!"
            }
            DanikView.Mode.TALK -> {
                title = "Даник говорит 💬"
                subtitle = "Отвечаю тебе — спрашивай ещё что-нибудь!"
            }
            DanikView.Mode.THINK -> {
                title = "Даник думает… 🤔"
                subtitle = "Секундочку, собираю умную мысль…"
            }
            DanikView.Mode.IDLE -> {
                title = "Я Даник • на связи!"
                subtitle = "Спроси что угодно или скажи «Танцуй!» 🕺"
            }
        }
        if (TimerManager.isRunning) {
            val s = TimerManager.remainingSeconds
            subtitle = "⏱ Таймер: %d:%02d • ".format(s / 60, s % 60) + subtitle
        }
        if (force || mode != lastEmittedMode || subtitle != lastEmittedSub) {
            lastEmittedMode = mode
            lastEmittedSub = subtitle
            for (l in listeners) l.onDanikVisual(mode, title, subtitle)
        }
    }

    fun danceFor(durationMs: Long = 10000L) {
        danceUntilMs = System.currentTimeMillis() + durationMs
        talkUntilMs = 0L
        walkUntilMs = 0L
        emitVisualIfNeeded(force = true)
    }

    fun isEndlessDance(): Boolean = danceForever

    fun toggleEndlessDance() {
        if (danceForever) {
            stopDance()
        } else {
            danceForever = true
            talkUntilMs = 0L
            walkUntilMs = 0L
            emitVisualIfNeeded(force = true)
        }
    }

    fun marchFor(durationMs: Long = 5000L) {
        walkUntilMs = System.currentTimeMillis() + durationMs
        danceUntilMs = 0L
        emitVisualIfNeeded(force = true)
    }

    private fun stopDance() {
        danceForever = false
        danceUntilMs = 0L
        walkUntilMs = 0L
        emitVisualIfNeeded(force = true)
    }

    private fun speakLocal(text: String, talkMs: Long = -1L, forceSpeak: Boolean = false) {
        val dur = if (talkMs > 0) talkMs else (2000L + text.length * 26L).coerceIn(2500L, 6500L)
        talkUntilMs = System.currentTimeMillis() + dur
        messages.add(ChatMessage(text = text, isUser = false))
        aiHistory.add(Pair("assistant", text.take(900)))
        trimHistory()
        notifyMessages()
        emitVisualIfNeeded(force = true)
        if (forceSpeak) voice.speak(text, force = true) else voice.speak(text, force = false)
    }

    private fun trimHistory() {
        while (aiHistory.size > 16) aiHistory.removeAt(0)
    }

    fun speakMessage(text: String) {
        voice.speak(text, force = true)
        talkUntilMs = System.currentTimeMillis() + 4000L
        emitVisualIfNeeded(force = true)
    }

    // ======================= PUBLIC ENTRY =======================

    fun send(raw: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { send(raw) }
            return
        }
        val text = raw.trim()
        if (text.isEmpty()) return

        // Cancel previous AI stream so user always gets instant response to new request
        genCounter.incrementAndGet()
        try { activeCall?.cancel() } catch (_: Exception) {}
        thinking = false
        streaming = false

        messages.add(ChatMessage(text = text, isUser = true))
        aiHistory.add(Pair("user", text.take(1200)))
        trimHistory()
        notifyMessages()

        val low = text.lowercase(Locale.getDefault())

        // Screen reading command (special pipeline that also works well when spoken via bubble)
        if (Regex("что (сейчас )?на экране|прочитай экран|что у меня на экране").containsMatchIn(low)) {
            handleScreenQuestion("Расскажи, что сейчас происходит на экране телефона и какие есть варианты.", false)
            return
        }

        // Weather command (Open-Meteo, бесплатно и без ключа!)
        val weatherToken = Regex("погод[аыуео]?\\b")
        if (weatherToken.containsMatchIn(low) && low.length <= 95) {
            var rawCity = ""
            val m1 = Regex("погод\\w*\\s+(?:в|во)\\s+(.+)").find(low)
            if (m1 != null) {
                rawCity = m1.groupValues[1]
            } else {
                val m2 = Regex("(?:в|во)\\s+([а-яёa-z][а-яёa-z\\- ]*)").find(low)
                if (m2 != null) rawCity = m2.groupValues[1]
            }
            val cleanedCity = rawCity.substringBefore(",")
                .substringBefore(" сегодня").substringBefore(" сейчас")
                .trim().trim('.', '!', '?', '«', '»', '"')
                .replace(Regex("[^\\p{L} \\-]"), "").trim()
            handleWeatherQuery(if (cleanedCity.length >= 2) cleanedCity else prefs.weatherCity)
            return
        }

        // Find phone loudly ("Найди телефон", "Где мой телефон — позови", "Сигнал найти телефон")
        if (low.contains("найди телефон") || low.contains("позови телефон") || low.contains("телефон потерял") ||
            (low.contains("где телефон") && low.length < 40)
        ) {
            val msg = "Поднимаю шум и включаю фонарик на 5 секунд — ищи, я здесь! 📣🔦"
            com.danik.helper.SoundHelper.signalFindPhone(appCtx)
            speakLocal(msg, forceSpeak = true)
            return
        }

        // Voice/text translate command: «Переведи на английский: добро пожаловать»
        if (low.trim().startsWith("переведи") && (low.contains("англий") || low.contains("русск"))) {
            val toEn = low.contains("англий")
            var body = text.trim().removePrefix("Переведи").trim()
            val cleanBody = body.replace(Regex("^(?:на\\s+)?(?:английский|русский)\\s*[:,-]?\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+(?:на\\s+)?(?:английский|русский)[.!?]*$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (cleanBody.isNotBlank()) {
                askTranslation(cleanBody, toEnglish = toEn)
                return
            }
        }

        val localReply = tryLocal(text, low)
        if (localReply != null) {
            speakLocal(localReply)
            return
        }

        askAiStreaming(text)
    }

    fun askAboutCurrentScreen(forceSpeak: Boolean = true) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { askAboutCurrentScreen(forceSpeak) }
            return
        }
        val svc = DanikAccessibilityService.instance
        if (svc == null) {
            messages.add(ChatMessage(text = "Посмотреть экран", isUser = true))
            notifyMessages()
            speakLocal(PhoneActions.noA11yHint(), forceSpeak = forceSpeak)
            return
        }
        messages.add(ChatMessage(text = "Даник, посмотри, что на экране! 👀", isUser = true))
        aiHistory.add(Pair("user", "Что у меня на экране?"))
        // First go to home screen so user sees phone not our settings card (unless in overlay scenario)
        svc.goHome()
        notifyMessages()
        main.postDelayed({
            val screenText = PhoneActions.readScreen(appCtx)
            if (screenText.isBlank()) {
                speakLocal("Сейчас на экране очень мало текста или картинки без текста 🙈 Попробуй сказать мне это в плавающем пузыре, открыв нужное приложение!", forceSpeak = forceSpeak)
            } else {
                handleScreenQuestion("Опиши коротко и понятно, что сейчас на экране и что можно сделать.", forceSpeak, screenText)
            }
        }, 1300L)
    }

    fun announceResult(text: String, danceMs: Long = 0L) {
        if (danceMs > 0) danceFor(danceMs)
        speakLocal(text)
    }

    fun askAiTask(displayText: String, taskPrompt: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { askAiTask(displayText, taskPrompt) }
            return
        }
        genCounter.incrementAndGet()
        try { activeCall?.cancel() } catch (_: Exception) {}
        thinking = false
        streaming = false
        messages.add(ChatMessage(text = displayText, isUser = true))
        aiHistory.add(Pair("user", displayText.take(1200)))
        trimHistory()
        notifyMessages()
        askAiStreaming(displayText, taskPrompt)
    }

    fun askTranslation(text: String, toEnglish: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { askTranslation(text, toEnglish) }
            return
        }
        val target = if (toEnglish) "английский" else "русский"
        val display = "${if (toEnglish) "🇬🇧" else "🇷🇺"} Переведи на $target:\n$text"
        genCounter.incrementAndGet()
        try { activeCall?.cancel() } catch (_: Exception) {}
        thinking = true
        streaming = false
        messages.add(ChatMessage(text = display, isUser = true))
        notifyMessages()

        val arr = JSONArray()
        arr.put(JSONObject().put("role", "system").put("content", prefs.buildSystemPrompt() + "\n\nПрямо сейчас работает режим ПЕРЕВОДЧИКА: переведи пользовательский текст на $target язык точно и естественно. Выдай ТОЛЬКО готовый перевод без комментариев, префиксов вроде «Перевод:» и без рассуждений. Не рассказывай про себя в этом ответе."))
        arr.put(JSONObject().put("role", "user").put("content", text))

        val placeholder = ChatMessage(text = "Перевожу на $target язык… 🌍", isUser = false)
        messages.add(placeholder)
        notifyMessages()
        emitVisualIfNeeded(force = true)
        val myGen = genCounter.get()
        worker.execute {
            try {
                val res = aiClient.chatStream(
                    messages = arr,
                    isCancelled = { myGen != genCounter.get() },
                    registerCall = { c -> if (myGen == genCounter.get()) activeCall = c else c.cancel() },
                    onPartial = { partial ->
                        main.post {
                            if (myGen == genCounter.get()) {
                                placeholder.text = partial
                                thinking = false
                                streaming = true
                                notifyMessagesThrottled()
                            }
                        }
                    }
                )
                main.post {
                    if (myGen != genCounter.get()) return@post
                    placeholder.text = cleanDisplayTags(res).trim()
                    thinking = false
                    streaming = false
                    notifyMessages()
                    talkUntilMs = System.currentTimeMillis() + 5000L
                    emitVisualIfNeeded(force = true)
                    voice.speak(placeholder.text, force = false)
                }
            } catch (e: Exception) {
                main.post {
                    if (myGen != genCounter.get()) return@post
                    placeholder.text = "Не получилось перевести сейчас (${e.message?.take(120) ?: "нет связи"}). Проверь интернет и попробуй ещё раз 🌍"
                    thinking = false
                    streaming = false
                    notifyMessages()
                    emitVisualIfNeeded(force = true)
                }
            }
        }
    }

    private fun handleWeatherQuery(city: String) {
        prefs.weatherCity = city
        thinking = true
        emitVisualIfNeeded(force = true)
        val placeholder = ChatMessage(text = "Смотрю погоду в «$city»… 🌤", isUser = false)
        messages.add(placeholder)
        notifyMessages()
        worker.execute {
            val res = com.danik.helper.WeatherClient.getWeatherText(city)
            main.post {
                placeholder.text = res
                thinking = false
                aiHistory.add(Pair("assistant", res.take(600)))
                trimHistory()
                notifyMessages()
                talkUntilMs = System.currentTimeMillis() + 6500L
                emitVisualIfNeeded(force = true)
                voice.speak(res, force = false)
            }
        }
    }

    private fun handleScreenQuestion(question: String, forceSpeak: Boolean, knownText: String? = null) {
        if (DanikAccessibilityService.instance == null) {
            speakLocal(PhoneActions.noA11yHint(), forceSpeak = forceSpeak)
            return
        }
        val txt = knownText ?: PhoneActions.readScreen(appCtx)
        if (txt.isBlank()) {
            speakLocal("Не смог прочитать текст на этом экране — возможно, там картинка или защита экрана от чтения 🙈", forceSpeak = forceSpeak)
            return
        }
        val prompt = "Пользователь спрашивает про свой экран телефона: «$question»\nВот видимый текст на экране (через спец. возможности):\n---\n$txt\n---\nОтветь как Даник коротко (2–5 предложений) и по-человечески, что сейчас на экране. Никогда не говори, что ты не Даник."
        askAiStreaming("Посмотри, что на моём экране", prompt, forceSpeak)
    }

    private fun wordsToNumbers(input: String): String {
        var out = input
        val pairs = listOf(
            "полчаса" to "30 минут",
            "полминуты" to "30 секунд",
            "тридцать" to "30",
            "пятнадцать" to "15",
            "двадцать" to "20",
            "десять" to "10",
            "восемь" to "8",
            "девять" to "9",
            "четыре" to "4",
            "пять" to "5",
            "шесть" to "6",
            "семь" to "7",
            "одну" to "1",
            "одна" to "1",
            "три" to "3",
            "два" to "2",
            "две" to "2"
        ).sortedByDescending { it.first.length }
        for ((w, n) in pairs) {
            val pattern = "(?<![\\p{L}\\d])" + Regex.escape(w) + "(?![\\p{L}\\d])"
            out = Regex(pattern).replace(out, n)
        }
        return out
    }

    // ======================= LOCAL COMMANDS (offline / instant) =======================

    private fun tryLocal(text: String, lowRaw: String): String? {
        val low = lowRaw.replace('ё', 'е').trim()

        // Stop dance
        if (Regex("хватит танцевать|останови танец|не танцуй|перестань танцевать|стоп танец").containsMatchIn(low)) {
            stopDance()
            return "Уф, хорошо потанцевали! Останавливаюсь и отдыхаю 😎"
        }

        // Dance! Uses dance_1..4 frames instantly (always works locally even without internet)
        if (low.contains("танц") || low.contains("танец") || low.contains("танцу") ||
            low.contains("дискотек") || Regex("\\bdance\\b").containsMatchIn(low)
        ) {
            if (low.contains("бесконеч") || low.contains("без остановки") || low.contains("не останавлив")) {
                danceForever = true
                danceUntilMs = Long.MAX_VALUE
                talkUntilMs = 0L
                emitVisualIfNeeded(force = true)
                return "Включаю БЕСКОНЕЧНЫЙ танец Даника! Скажи «хватит танцевать» или выключи в «Фишках», когда устанешь 🕺🔁"
            } else {
                danceForever = false
                danceFor(11000L)
                return LocalBrain.dancePhrases.random()
            }
        }

        // March / steps (uses idle_1..4 frames in march cycle)
        if (low.matches(Regex("(помаршируй|марш|поприветствуй|помахай)[!\\. ]*"))) {
            marchFor(5000L)
            return LocalBrain.marchPhrases.random()
        }

        // Identity — always Danik!
        if (low.contains("кто ты") || low.contains("как тебя зовут") || low.contains("твое имя") ||
            low.contains("какая ты модель") || low.contains("какая модель") ||
            (low.contains("квен") && low.contains("ты")) || low.contains("ты мус") || low.contains("ты qwen")
        ) {
            return LocalBrain.identityText()
        }

        // Help / capabilities
        if (low.contains("что ты умеешь") || low.contains("список команд") || low == "команды" ||
            low.contains("помощь") || low.contains("что умеешь") || low == "команды" || low == "помощь"
        ) {
            return LocalBrain.helpText()
        }

        // Time & date
        if (low.contains("который час") || low.contains("сколько времени") ||
            Regex("(^|[ ,])время([?!., ]|$)").containsMatchIn(low)
        ) {
            return "Сейчас ${LocalBrain.nowTime()}! Часики тикают, а Даник с тобой ⏰"
        }
        if (low.contains("какой сегодня день") || low.contains("какой день сегодня") ||
            low.contains("какая дата") || low.contains("какое число")
        ) {
            return "Сегодня ${LocalBrain.todayDate()} 📅"
        }

        // Battery & storage
        if (low.contains("заряд") || low.contains("батарея") || low.contains("батарейк")) {
            return PhoneActions.batteryInfo(appCtx)
        }
        if (low.contains("свободно места") || low.contains("места на телефоне") || low.contains("свободной памяти")) {
            return PhoneActions.storageInfo()
        }

        // Jokes
        if (low.contains("шутк") || low.contains("анекдот") || low.contains("рассмеши") || low.contains("рассмешить")) {
            return LocalBrain.jokes.random()
        }

        // Math
        val math = LocalBrain.tryMath(text)
        if (math != null) {
            return "Получается ${LocalBrain.formatNumber(math)}! Считал на все 100 пикселей 🧮✨"
        }

        // Volume
        if (Regex("громче|прибавь звук|прибавить звук|увеличь звук|увеличь громкость").containsMatchIn(low) && low.length < 40) {
            return PhoneActions.volume(appCtx, AudioManager.ADJUST_RAISE)
        }
        if (Regex("тише|убавь звук|уменьши громкость|сделай потише").containsMatchIn(low) && low.length < 40) {
            return PhoneActions.volume(appCtx, AudioManager.ADJUST_LOWER)
        }

        // Torch
        if (low.contains("фонарик") && low.length < 40) {
            val explicit = when {
                low.contains("выключ") -> false
                low.contains("включ") -> true
                else -> null
            }
            return PhoneActions.torch(appCtx, explicit)
        }

        // Brightness with number
        val brightMatch = Regex("яркост\\w*\\s*(?:на\\s*)?(\\d{1,3})").find(low)
        if (brightMatch != null) {
            val pct = brightMatch.groupValues[1].toIntOrNull() ?: 50
            return PhoneActions.setBrightness(appCtx, pct)
        }

        // Wi-Fi / Bluetooth / Display / system settings
        if ((low.contains("вай") || low.contains("wi-fi") || low.contains("wifi")) && low.contains("открой")) {
            return PhoneActions.openSettingsAction(appCtx, Settings.ACTION_WIFI_SETTINGS, "Открыл настройки Wi-Fi! 📶").second
        }
        if ((low.contains("блютуз") || low.contains("bluetooth")) && (low.contains("открой") || low.contains("включ"))) {
            return PhoneActions.openSettingsAction(appCtx, Settings.ACTION_BLUETOOTH_SETTINGS, "Открыл настройки Bluetooth! 🎧").second
        }
        if (low == "открой настройки" || low == "открой настройки телефона" || low == "настройки телефона") {
            return PhoneActions.openSettingsAction(appCtx, Settings.ACTION_SETTINGS, "Вот настройки телефона! ⚙️").second
        }

        // Global buttons via Accessibility
        if (Regex("^(нажми )?(кнопку )?домой[!.]?$|^на главный экран[!.]?$|^рабочий стол[!.]?$").containsMatchIn(low)) {
            return PhoneActions.pressHome(appCtx)
        }
        if (Regex("^назад[!.]?$|^вернись назад[!.]?$|^кнопка назад").containsMatchIn(low)) {
            return PhoneActions.pressBack(appCtx)
        }
        if (low.contains("недавние приложения") || low == "открой недавние") {
            return PhoneActions.pressRecents(appCtx)
        }
        if (low.contains("открой шторк") || low.contains("открой уведомления")) {
            return PhoneActions.openNotifications(appCtx)
        }
        if (low.contains("заблокируй экран") || low.contains("заблокируй телефон") || low == "выключи экран") {
            return PhoneActions.lockScreen(appCtx)
        }
        if (low.contains("скриншот") || low.contains("сними экран")) {
            val answerPlaceholder = PhoneActions.takeScreenshot(appCtx) { finalMsg ->
                main.post { speakLocal(finalMsg, forceSpeak = false) }
            }
            return "$answerPlaceholder Нажми «Домой» быстрее, чтобы я сфоткал нужный экран! 😄"
        }

        // Notes
        val noteMatch = Regex("^(?:запомни|заметка)\\s+(.+)$").find(text, 0)
        if (noteMatch != null) {
            val note = noteMatch.groupValues[1].trim()
            if (note.isNotEmpty()) {
                val list = prefs.getNotes()
                list.add(note)
                prefs.setNotes(list)
                return "Записал в память! 📝 «$note» — теперь точно не забудем. Спроси «Мои заметки», когда понадобится."
            }
        }
        if (low.contains("мои заметки") || low.contains("покажи заметки") || low.contains("список заметок")) {
            val notes = prefs.getNotes()
            if (notes.isEmpty()) return "В моей тетрадке пусто 🫧 Скажи «Запомни …», и я сохраню заметку!"
            return "Твои заметки (всего ${notes.size}): 📝\n" +
                    notes.takeLast(15).mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
        }

        // Reminder with custom text: «Напомни через 10 минут выпить воду»
        val remIdx = low.indexOf("напомни")
        if (remIdx in 0..18) {
            val rawAfter = low.substring(remIdx + "напомни".length)
            val cleaned = wordsToNumbers(rawAfter).trim().removePrefix("через").trim().removePrefix("что").trim().replace(Regex("^минуту\\b"), "1 минуту").replace(Regex("^секунду\\b"), "1 секунду")
            // Split duration (first part with number/words of time) from reminder text
            val durRegex = Regex("^((?:\\d+\\s*(?:час\\w*|ч\\b|минут\\w*|мин\\w*|секунд\\w*|сек\\w*))+)\\s+(.+)$")
            val dm = durRegex.find(cleaned)
            if (dm != null) {
                val durStr = dm.groupValues[1]
                val what = dm.groupValues[2].trim()
                val secs = LocalBrain.parseDurationSeconds(durStr, 60L)
                TimerManager.start(appCtx, secs, "Напоминание: $what") { emitVisualIfNeeded(force = true) }
                emitVisualIfNeeded(force = true)
                val mPart = secs / 60
                val sPart = secs % 60
                val label = if (mPart > 0) "$mPart мин" + (if (sPart > 0) " $sPart сек" else "") else "$sPart сек"
                return "Будильник-напоминалка стоит! Через $label напомню: «$what»! 💛⏱"
            } else {
                val secs = LocalBrain.parseDurationSeconds(cleaned, 60L)
                TimerManager.start(appCtx, secs, "Напоминание: делай своё дело!") { emitVisualIfNeeded(force = true) }
                emitVisualIfNeeded(force = true)
                return "Поставил напоминание на ${secs} сек! Скажи «Напомни через 10 минут попить воды», чтобы я записал, что именно напомнить 😉"
            }
        }

        // Timer (cancel first, then start)
        if (low.contains("таймер") && (low.contains("отмени") || low.contains("стоп") || low.contains("выключи") || low.contains("сбрось"))) {
            TimerManager.cancel()
            emitVisualIfNeeded(force = true)
            return "Таймер выключил! Больше не пищит 🔕"
        }
        if (low.contains("таймер")) {
            val secs = LocalBrain.parseDurationSeconds(wordsToNumbers(low), 60L)
            TimerManager.start(appCtx, secs, "Таймер от Даника") {
                emitVisualIfNeeded(force = true)
            }
            emitVisualIfNeeded(force = true)
            val mins = secs / 60
            val secPart = secs % 60
            val label = when {
                mins > 0 && secPart > 0 -> "$mins мин $secPart сек"
                mins > 0 -> "$mins мин"
                else -> "$secPart сек"
            }
            return "Таймер на $label запущен! Отсчёт пошёл — как только время выйдет, Даник позовёт! ⏱🔔"
        }

        // Alarm clock
        if (low.contains("будильник") && !low.contains("приложение")) {
            val m = Regex("на\\s+(\\d{1,2})(?:[:.](\\d{2}))?\\s*(утра|вечера|дня|ночи)?").find(low)
            var h = m?.groupValues?.get(1)?.toIntOrNull() ?: 7
            val min = m?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val part = m?.groupValues?.get(3) ?: ""
            if ((part == "вечера" || part == "дня") && h < 12) h += 12
            if (part == "ночи" && h == 12) h = 0
            return PhoneActions.setAlarm(appCtx, h, min).second
        }

        // Open Play Market search
        val pmMatch = Regex("(?:поиск в (?:плей|play)|найди в плей маркете|скачай приложение)\\s+(.+)").find(low)
        if (pmMatch != null) {
            return PhoneActions.openPlayStoreSearch(appCtx, pmMatch.groupValues[1].trim()).second
        }

        // Files summary in chat ("что в загрузках?", "покажи файлы", etc.)
        if (Regex("что в загрузках|что в папке|что в документах|список файлов|покажи файлы|какие файлы").containsMatchIn(low)) {
            val hint = when {
                low.contains("загруз") -> "Download"
                low.contains("документ") -> "Documents"
                low.contains("dcim") || low.contains("камер") -> "DCIM"
                low.contains("картин") || low.contains("фото") -> "Pictures"
                low.contains("музык") -> "Music"
                else -> "Download"
            }
            return PhoneActions.listFilesSummary(hint)
        }

        // Click on visible button via Accessibility
        val clickMatch = Regex("^(?:нажми(?: на)?(?: кнопку)?|кликни(?: по)?|тыкни)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text.trim())
        if (clickMatch != null) {
            val target = clickMatch.groupValues[1].trim()
            // Ignore long explanations (avoid hijacking questions like "нажми рассказать почему...")? Short targets only
            if (target.length <= 45) return PhoneActions.clickOnScreen(appCtx, target)
        }

        // Scroll screen
        if (Regex("листай вниз|прокрути вниз|листни вниз").containsMatchIn(low)) return PhoneActions.scrollScreen(appCtx, true)
        if (Regex("листай вверх|прокрути вверх|листни вверх").containsMatchIn(low)) return PhoneActions.scrollScreen(appCtx, false)

        // Open app commands: «открой …», «запусти …»
        val openMatch = Regex("^(?:открой|открыть|запусти|запускай)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text.trim())
        if (openMatch != null && openMatch.groupValues[1].length <= 45) {
            val target = openMatch.groupValues[1]
            return PhoneActions.openApp(appCtx, target).second
        }

        // Simple greetings
        if (Regex("^(привет|приветик|здравствуй|здравствуйте|хай|ку|доброе утро|добрый день|добрый вечер)[! ,😊👋✨]*$").containsMatchIn(low)) {
            return LocalBrain.greetings.random()
        }

        return null
    }

    // ======================= AI CONVERSATION =======================

    private fun askAiStreaming(displayUserPrompt: String, promptToModel: String = displayUserPrompt, forceSpeak: Boolean = false) {
        val myGen = genCounter.incrementAndGet()
        thinking = true
        streaming = false
        val placeholder = ChatMessage(text = "Думаю… 🤔", isUser = false)
        messages.add(placeholder)
        notifyMessages()
        emitVisualIfNeeded(force = true)

        val systemText = prefs.buildSystemPrompt() + "\n\nКонтекст устройства прямо сейчас:\n" +
                "- Сейчас: ${LocalBrain.nowTime()}, ${LocalBrain.todayDate()}\n" +
                "- Спец. возможности (нажатия по кнопкам, скриншоты, домой/назад): " +
                (if (DanikAccessibilityService.isEnabled(appCtx)) "ВКЛЮЧЕНЫ" else "НЕ включены (если пользователь просит такое, дай мягко понять нажать кнопку в чате или перейти во вкладку Телефон)") + "\n" +
                "- Плавающий пузырь: " + (if (prefs.overlayEnabled) "включён" else "выключен") + "\n"

        val arr = JSONArray()
        arr.put(JSONObject().put("role", "system").put("content", systemText))
        val prev = aiHistory.dropLast(1).takeLast(12)
        for ((role, content) in prev) {
            if (role == "user" || role == "assistant") {
                arr.put(JSONObject().put("role", role).put("content", content))
            }
        }
        arr.put(JSONObject().put("role", "user").put("content", promptToModel))

        worker.execute {
            try {
                val raw = aiClient.chatStream(
                    messages = arr,
                    isCancelled = { myGen != genCounter.get() },
                    registerCall = { c -> if (myGen == genCounter.get()) activeCall = c else c.cancel() },
                    onPartial = { partial ->
                        main.post {
                            if (myGen == genCounter.get()) {
                                val clean = cleanDisplayTags(partial)
                                placeholder.text = if (clean.isBlank()) "Говорю… 💬" else clean
                                thinking = false
                                streaming = true
                                notifyMessagesThrottled()
                                emitVisualIfNeeded(force = false)
                            }
                        }
                    }
                )
                main.post {
                    if (myGen == genCounter.get()) {
                        val clean = cleanDisplayTags(raw).ifBlank { "Я Даник — выполнил! 😎" }
                        placeholder.text = clean
                        thinking = false
                        streaming = false
                        aiHistory.add(Pair("assistant", clean.take(1000)))
                        trimHistory()
                        notifyMessages()
                        executeAiTags(raw)
                        talkUntilMs = System.currentTimeMillis() + (2500L + clean.length * 22L).coerceAtMost(7000L)
                        emitVisualIfNeeded(force = true)
                        if (forceSpeak) voice.speak(clean, force = true) else voice.speak(clean, force = false)
                    }
                }
            } catch (e: Exception) {
                main.post {
                    if (myGen == genCounter.get()) {
                        thinking = false
                        streaming = false
                        val msg = e.message ?: "Даник запутался в проводах — попробуй ещё раз чуть позже! 😅"
                        placeholder.text = msg
                        aiHistory.add(Pair("assistant", "Сейчас лимит облачных моделей занят, но локальные функции работают."))
                        trimHistory()
                        notifyMessages()
                        talkUntilMs = System.currentTimeMillis() + 3500L
                        emitVisualIfNeeded(force = true)
                        if (prefs.ttsEnabled || forceSpeak) voice.speak(msg, force = true)
                    }
                }
            }
        }
    }

    // ======================= AI COMMAND TAGS =======================

    private val simpleTags: Map<String, () -> String> by lazy {
        mapOf(
            "DANCE" to { danceFor(11000L); "" },
            "HOME" to { PhoneActions.pressHome(appCtx) },
            "BACK" to { PhoneActions.pressBack(appCtx) },
            "RECENTS" to { PhoneActions.pressRecents(appCtx) },
            "NOTIFICATIONS" to { PhoneActions.openNotifications(appCtx) },
            "LOCK" to { PhoneActions.lockScreen(appCtx) },
            "VOL_UP" to { PhoneActions.volume(appCtx, AudioManager.ADJUST_RAISE) },
            "VOL_DOWN" to { PhoneActions.volume(appCtx, AudioManager.ADJUST_LOWER) },
            "TORCH_ON" to { PhoneActions.torch(appCtx, true) },
            "TORCH_OFF" to { PhoneActions.torch(appCtx, false) },
            "OPEN_WIFI" to { PhoneActions.openSettingsAction(appCtx, Settings.ACTION_WIFI_SETTINGS, "Wi-Fi").second },
            "OPEN_BT" to { PhoneActions.openSettingsAction(appCtx, Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth").second },
            "OPEN_SETTINGS" to { PhoneActions.openSettingsAction(appCtx, Settings.ACTION_SETTINGS, "Настройки").second },
            "OPEN_FILES" to { PhoneActions.openOwnFilesTab(appCtx); "Открыл файлы 📂" }
        )
    }

    private fun executeAiTags(raw: String) {
        try {
            for ((key, action) in simpleTags) {
                val re = Regex("\\[\\s*$key\\s*\\]", RegexOption.IGNORE_CASE)
                if (re.containsMatchIn(raw)) {
                    action.invoke()
                    // If action returned an important notice (like no accessibility permission), whisper via toast
                }
            }
            for (m in Regex("\\[\\s*OPEN_APP\\s*:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE).findAll(raw)) {
                val res = PhoneActions.openApp(appCtx, m.groupValues[1])
                if (!res.first) PhoneActions.toast(appCtx, res.second)
            }
            for (m in Regex("\\[\\s*CLICK\\s*:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE).findAll(raw)) {
                val msg = PhoneActions.clickOnScreen(appCtx, m.groupValues[1].trim())
                PhoneActions.toast(appCtx, msg)
            }
            for (m in Regex("\\[\\s*TYPE\\s*:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE).findAll(raw)) {
                val msg = PhoneActions.typeOnScreen(appCtx, m.groupValues[1])
                PhoneActions.toast(appCtx, msg)
            }
            for (m in Regex("\\[\\s*NOTE\\s*:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE).findAll(raw)) {
                val n = m.groupValues[1].trim()
                if (n.isNotEmpty()) {
                    val list = prefs.getNotes()
                    list.add(n)
                    prefs.setNotes(list)
                }
            }
        } catch (_: Exception) {}
    }

    private fun cleanDisplayTags(raw: String): String {
        var s = raw
        for (key in simpleTags.keys) {
            s = s.replace(Regex("\\s*\\[\\s*$key\\s*\\]", RegexOption.IGNORE_CASE), " ")
        }
        s = s.replace(Regex("\\s*\\[\\s*(OPEN_APP|CLICK|TYPE|NOTE)\\s*:[^\\]]*\\]", RegexOption.IGNORE_CASE), " ")
        // Hide half-streamed command at the end (e.g. "[OPEN_")
        s = s.replace(Regex("\\s*\\[[A-Z][A-Z_]*(:[^\\]]*)?$"), "")
        return s.replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
