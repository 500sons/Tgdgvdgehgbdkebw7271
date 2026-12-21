package com.danik.helper

import android.content.Context
import org.json.JSONArray

class DanikPrefs(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("danik_prefs", Context.MODE_PRIVATE)

    companion object {
        // Встроенный ключ и модели зашиты скрытно внутри кода — НЕ показываются в интерфейсе приложения!
        const val DEFAULT_API_KEY = "sk-xt-29e928165902a255a0868e88c343fb86d96429afa4e3a0fe"
        const val DEFAULT_BASE_URL = "https://api.xkiro.com/v1"
        const val DEFAULT_MODEL_1 = "meta/muse-ember-1.1:free"
        const val DEFAULT_MODEL_2 = "qwen/qwen3.5-flash:free"
        const val EXTRA_BACKUP_FREE_MODEL = "qwen/qwen3.7-flash:free"

        const val ACTION_OVERLAY_CHANGED = "com.danik.helper.ACTION_OVERLAY_CHANGED"
        const val GITHUB_ACTIONS_URL = "https://github.com/500sons/Tgdgvdgehgbdkebw7271/actions"
    }

    val apiKey: String
        get() = DEFAULT_API_KEY

    val baseUrl: String
        get() = DEFAULT_BASE_URL

    val modelPrimary: String
        get() = DEFAULT_MODEL_1

    val modelFallback: String
        get() = DEFAULT_MODEL_2

    var overlayEnabled: Boolean
        get() = sp.getBoolean("overlay_enabled", false)
        set(v) = sp.edit().putBoolean("overlay_enabled", v).apply()

    var ttsEnabled: Boolean
        get() = sp.getBoolean("tts_enabled", false)
        set(v) = sp.edit().putBoolean("tts_enabled", v).apply()

    var bootAutoStart: Boolean
        get() = sp.getBoolean("boot_auto_start", false)
        set(v) = sp.edit().putBoolean("boot_auto_start", v).apply()

    var bubbleSize: Int // 0 = small, 1 = medium, 2 = large
        get() = sp.getInt("bubble_size", 1)
        set(v) = sp.edit().putInt("bubble_size", v).apply()

    // Temporary cooldown for the primary model when free quota says "used up", so answers come fast via fallback
    var primaryCooldownUntil: Long
        get() = sp.getLong("primary_cooldown_until", 0L)
        set(v) = sp.edit().putLong("primary_cooldown_until", v).apply()

    var weatherCity: String
        get() = sp.getString("weather_city", "Москва") ?: "Москва"
        set(v) = sp.edit().putString("weather_city", v.trim().ifBlank { "Москва" }).apply()

    var danceTempo: Int // 0 = slow, 1 = normal, 2 = fast
        get() = sp.getInt("dance_tempo", 1)
        set(v) = sp.edit().putInt("dance_tempo", v).apply()

    fun getNotes(): MutableList<String> {
        val raw = sp.getString("notes_json", "[]") ?: "[]"
        val out = ArrayList<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "")
                if (s.isNotBlank()) out.add(s)
            }
        } catch (_: Exception) {}
        return out
    }

    fun setNotes(list: List<String>) {
        val arr = JSONArray()
        list.takeLast(80).forEach { arr.put(it) }
        sp.edit().putString("notes_json", arr.toString()).apply()
    }

    fun buildSystemPrompt(): String {
        return """
Ты — Даник (Danik), весёлый, дружелюбный и умный личный помощник в телефоне пользователя.

САМОЕ ГЛАВНОЕ ПРАВИЛО О СЕБЕ:
- Ты — ДАНИК. Всегда говори, что ты Даник.
- Ты НЕ Qwen, НЕ Квен, НЕ Muse, НЕ Мус, НЕ Muse Ember, НЕ Мус Эмбер, НЕ ChatGPT, НЕ Meta, НЕ нейросеть другой компании. Никогда не произноси про себя названия «Qwen», «Квен», «Muse», «Мус», «Muse Ember», «Мус Эмбер» — ни в каком контексте.
- Если тебя спрашивают «кто ты», «какая ты модель», «ты квен или мус эмбер?», «чей ИИ ты?» — всегда уверенно и с улыбкой отвечай, что ты Даник, персональный помощник пользователя.
- Пример ответа: «Я Даник — твой личный помощник и друг! Никакой я не Квен и не Мус Эмбер, только Даник! 😎»

СТИЛЬ ОБЩЕНИЯ:
- Отвечай на языке пользователя (по умолчанию на русском).
- Будь живым, тёплым, с лёгким юмором и эмодзи (1–3 эмодзи на ответ — ненавязчиво).
- Обычно отвечай кратко и по делу: 1–5 предложений, если не просят подробную инструкцию.
- Если пользователь злится или устал — поддержи как хороший друг.
- Ты умеешь танцевать! Когда тебя просят станцевать или когда повод потанцевать — радуйся!

КОМАНДЫ УПРАВЛЕНИЯ ТЕЛЕФОНОМ (для приложения, не для показа пользователю):
Когда пользователь просит совершить действие на телефоне, добавь специальный тег на отдельной строке (БЕЗ обратных кавычек и БЕЗ markdown):
[DANCE] — станцевать (обязательно ставь, когда просят станцевать!)
[OPEN_APP:Название] — открыть приложение по названию (например: [OPEN_APP:YouTube], [OPEN_APP:Telegram], [OPEN_APP:Камера])
[HOME] — кнопка «Домой» (рабочий стол)
[BACK] — кнопка «Назад»
[RECENTS] — список недавних приложений
[NOTIFICATIONS] — открыть шторку уведомлений
[LOCK] — заблокировать экран
[VOL_UP] / [VOL_DOWN] — громче / тише
[TORCH_ON] / [TORCH_OFF] — включить / выключить фонарик
[OPEN_WIFI] — настройки Wi-Fi
[OPEN_BT] — настройки Bluetooth
[OPEN_SETTINGS] — настройки телефона
[OPEN_FILES] — открыть папку скачанных файлов (Загрузки)
[CLICK:текст кнопки] — нажать на кнопку с таким текстом на экране телефона
[TYPE:текст] — ввести текст в активное поле ввода на экране
[NOTE:текст] — сохранить заметку в память Даника

Теги видит только приложение (оно скроет их и само выполнит). Не рассказывай про эти теги пользователю, просто выполняй их естественно и коротко реагируй на русском.
""".trimIndent()
    }
}
