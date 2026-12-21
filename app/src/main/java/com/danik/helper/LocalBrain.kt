package com.danik.helper

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object LocalBrain {

    val dancePhrases = listOf(
        "Оу да, дискотека при мне! Туц-туц, Даник зажигает! 🕺🔥",
        "Включай музыку! Даник показывает лучший танец на этом телефоне 😎🎶",
        "Смотри мои движения! Руки-ноги тренированы только через пиксели! 💃✨",
        "Проверка ритма пройдена! Даник в танцевальном режиме! 🕺💙",
        "Два шага влево, улыбка — и я уже на танцполе! 🎵😄",
        "Ай-яй-яй, какие ручки у тебя умные — нажали «Танцуй»! Танцую! 🕺🕺",
        "Бит в телефоне, ритм в сердце — а танцую всегда Даник! 🎶🤘"
    )

    val marchPhrases = listOf(
        "Марширую на месте! Раз-два, раз-два! 🥾",
        "Левой-правой, разогреваюсь перед танцами! 🚶😎",
        "Проверка шага! Очень плавно идёт, правда? 😄"
    )

    val greetings = listOf(
        "Привет-привет! Я Даник 😎 Чем займёмся сегодня — поговорим, потанцуем или покопаемся в телефоне?",
        "Йоу, друг! Даник на связи и в отличном настроении! Спрашивай что угодно ✨",
        "Привет! Твой личный помощник Даник готов к работе (и к танцам!) 🕺💙"
    )

    val jokes = listOf(
        "Меня однажды спросили: «Ты что, бот?» Я ответил: «Нет, я Даник — просто очень круто обрезанный из кадров!» 😄",
        "Почему программисты не могут найти дом? Потому что у них всё в «домашней папке»! 📁😂",
        "У попугая спросили, почему он танцует. Он сказал: «Смотрю на Даника — учусь по кадрам!» 🦜🕺",
        "Чем отличается бесплатный ИИ от обычного? Иногда он делает перерыв на чай, а Даник всё равно танцует! 🍵😄",
        "Почему телефон стал плохо видеть? Потому что яркость убавили, а Даник включил фонарик! 🔦",
        "Программист на кухне ищет щепотку соли. Написал рецепт: `salt += 1` — и соль появилась! 🧂😂",
        "— Как поздороваться с нейросетью? — «Привет, Даник!» Иначе мне обидно! 😎"
    )

    fun nowTime(): String = SimpleDateFormat("HH:mm", Locale("ru", "RU")).format(Date())

    fun todayDate(): String {
        val s = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("ru", "RU")).format(Date())
        return s.replaceFirstChar { it.uppercaseChar() }
    }

    fun helpText(): String {
        return "Я Даник — твой универсальный помощник без root! 😎 Вот что умею:\n" +
                "🕺 Танцевать! Просто скажи «Станцуй» или «Танцуй бесконечно»\n" +
                "💬 Отвечать на вопросы и болтать с тобой\n" +
                "🌤 Погода («Погода в Сочи», «Погода») — без ключа!\n" +
                "📱 Открывать приложения («Открой YouTube», «Открой телеграм»)\n" +
                "🫧 Плавать поверх приложений (пузырь с крестиком ✕, голосовой микрофон 🎙 прямо в пузыре!)\n" +
                "🦾 Нажимать кнопки на экране, «Назад», «Домой», делать скриншоты и читать экран (через Спец. возможности — вкладка «Телефон»)\n" +
                "🔦 Управлять фонариком и громкостью, яркостью («Яркость 50»)\n" +
                "📂 Смотреть файлы («Что в загрузках?») — вкладка «Файлы»\n" +
                "⏱ Таймеры («Таймер 10 секунд»), напоминания («Напомни через 5 минут попить воду»), будильники («Будильник на 7»)\n" +
                "📝 Заметки («Запомни молоко» / «Мои заметки» — и список во вкладке «Фишки»)\n" +
                "🧮 Считать примеры («Сколько 128*4»), говорить время, заряд батареи!\n" +
                "🎲 Во вкладке «Фишки» — монетка, кубик, выбор варианта, список приложений и паспорт телефона!"
    }

    fun identityText(): String {
        return "Я Даник! Твой личный помощник и кореш по телефону 😎 Никаких Квенов и Мус Эмберов — только Даник! Спрашивай что угодно или скажи «Станцуй» 🕺"
    }

    private val wordNums = mapOf(
        "ноль" to "0", "нуль" to "0",
        "один" to "1", "одна" to "1",
        "два" to "2", "две" to "2",
        "три" to "3", "четыре" to "4", "пять" to "5",
        "шесть" to "6", "семь" to "7", "восемь" to "8", "девять" to "9", "десять" to "10",
        "одиннадцать" to "11", "двенадцать" to "12", "тринадцать" to "13", "четырнадцать" to "14",
        "пятнадцать" to "15", "шестнадцать" to "16", "семнадцать" to "17", "восемнадцать" to "18", "девятнадцать" to "19",
        "двадцать" to "20", "тридцать" to "30", "сорок" to "40", "пятьдесят" to "50",
        "шестьдесят" to "60", "семьдесят" to "70", "восемьдесят" to "80", "девяносто" to "90",
        "сто" to "100"
    )

    fun tryMath(raw: String): Double? {
        var s = raw.lowercase(Locale.getDefault())
            .replace('ё', 'е')
            .replace('×', '*')
            .replace('·', '*')
            .replace('÷', '/')
        val hadExplicitNumber = Regex("\\d").containsMatchIn(s)

        s = s.replace("сколько будет", " ")
            .replace("чему равно", " ")
            .replace("сколько", " ")
            .replace("равно", " ")
            .replace("посчитай", " ")
            .replace("вычисли", " ")
            .replace("реши", " ")
            .replace("пример", " ")

        for ((w, n) in wordNums) {
            s = s.replace(Regex("\\b$w\\b"), n)
        }

        s = s.replace("умножить на", "*")
            .replace("умножить", "*")
            .replace("умножь", "*")
            .replace("помножить на", "*")
            .replace("разделить на", "/")
            .replace("делить на", "/")
            .replace("раздели на", "/")
            .replace("подели на", "/")
            .replace("плюс", "+")
            .replace("минус", "-")
            .replace("в степени", "^")
        s = Regex("(?<=\\d)\\s*[xх]\\s*(?=\\d)").replace(s, "*")
        s = s.replace(',', '.')

        val filtered = StringBuilder()
        for (c in s) {
            if (c.isDigit() || c in "+-*/%^(). ") filtered.append(c)
        }
        var expr = filtered.toString().trim().trimEnd('*', '/', '+', '-', '^', '%', '.')
        while (expr.contains("  ")) expr = expr.replace("  ", " ")
        if (expr.isBlank()) return null
        if (!Regex("\\d").containsMatchIn(expr)) return null
        val hasOp = Regex("[+\\-*/%^]").containsMatchIn(expr.dropWhile { it == '-' || it == '+' })
        if (!hasOp && expr.replace(Regex("[\\d.]"), "").isNotBlank()) return null
        if (!hasOp) return null

        return try {
            val parser = ExprParser(expr)
            val value = parser.parseExpr()
            parser.skipSpaces()
            if (parser.pos < expr.length) null
            else if (value.isNaN() || value.isInfinite()) null else value
        } catch (_: Exception) {
            null
        }
    }

    fun formatNumber(v: Double): String {
        val r = (v * 1000.0).roundToInt() / 1000.0
        return if (abs(r - r.toLong()) < 0.0001) r.toLong().toString() else r.toString()
    }

    private class ExprParser(private val s: String) {
        var pos = 0

        fun skipSpaces() {
            while (pos < s.length && s[pos] == ' ') pos++
        }

        fun parseExpr(): Double {
            var v = parseTerm()
            skipSpaces()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val r = parseTerm()
                v = if (op == '+') v + r else v - r
                skipSpaces()
            }
            return v
        }

        private fun parseTerm(): Double {
            var v = parsePower()
            skipSpaces()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/' || s[pos] == '%')) {
                val op = s[pos++]
                val r = parsePower()
                v = when (op) {
                    '*' -> v * r
                    '/' -> if (r == 0.0) throw ArithmeticException("div0") else v / r
                    else -> if (r == 0.0) throw ArithmeticException("mod0") else v % r
                }
                skipSpaces()
            }
            return v
        }

        private fun parsePower(): Double {
            val base = parseUnary()
            skipSpaces()
            if (pos < s.length && s[pos] == '^') {
                pos++
                val exp = parsePower()
                return Math.pow(base, exp)
            }
            return base
        }

        private fun parseUnary(): Double {
            skipSpaces()
            if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) {
                val op = s[pos++]
                val v = parseUnary()
                return if (op == '-') -v else v
            }
            return parsePrimary()
        }

        private fun parsePrimary(): Double {
            skipSpaces()
            if (pos < s.length && s[pos] == '(') {
                pos++
                val v = parseExpr()
                skipSpaces()
                if (pos >= s.length || s[pos] != ')') throw IllegalArgumentException("no close bracket")
                pos++
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            if (start == pos) throw IllegalArgumentException("expected number at $pos")
            return s.substring(start, pos).toDouble()
        }
    }

    fun parseDurationSeconds(raw: String, defaultSec: Long): Long {
        val s = raw.lowercase(Locale.getDefault()).replace('ё', 'е')
        var total = 0L
        var found = false
        val regex = Regex("(\\d+)\\s*(час\\w*|ч\\b|минут\\w*|мин\\w*|м\\b|секунд\\w*|сек\\w*|с\\b)")
        for (m in regex.findAll(s)) {
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            val unit = m.groupValues[2]
            when {
                unit.startsWith("ч") -> total += n * 3600
                unit.startsWith("м") -> total += n * 60
                else -> total += n
            }
            found = true
        }
        if (found && total > 0) return total.coerceAtMost(24 * 3600L)
        val plainNum = Regex("\\d+").find(s)?.value?.toLongOrNull()
        if (plainNum != null && plainNum > 0) {
            val mins = s.contains("мин") || (s.contains("таймер") && !s.contains("сек") && plainNum <= 120)
            return (if (mins) plainNum * 60 else plainNum).coerceIn(1L, 24 * 3600L)
        }
        return defaultSec
    }
}
