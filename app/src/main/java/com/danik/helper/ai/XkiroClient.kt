package com.danik.helper.ai

import com.danik.helper.DanikPrefs
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ModelFailException(
    val code: Int,
    override val message: String,
    val quotaOrRate: Boolean = false
) : Exception("[$code] $message")

class XkiroClient(private val prefs: DanikPrefs) {

    companion object {
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }

    /**
     * Tries user's primary model first (meta/muse-ember-1.1:free) and on error falls back to
     * user's fallback model (qwen/qwen3.5-flash:free). If primary recently hit free-quota exhaustion
     * (503 / quota used up), uses a short 5-minute cooldown so answers via fallback are instant.
     */
    fun chatStream(
        messages: JSONArray,
        isCancelled: () -> Boolean,
        registerCall: (Call) -> Unit,
        onPartial: (String) -> Unit
    ): String {
        val candidates = LinkedHashSet<String>()
        val now = System.currentTimeMillis()
        val pPrimary = prefs.modelPrimary.trim().ifBlank { DanikPrefs.DEFAULT_MODEL_1 }
        val pFallback = prefs.modelFallback.trim().ifBlank { DanikPrefs.DEFAULT_MODEL_2 }

        if (pPrimary == DanikPrefs.DEFAULT_MODEL_1) {
            if (now >= prefs.primaryCooldownUntil) candidates.add(pPrimary)
        } else {
            candidates.add(pPrimary)
        }
        candidates.add(pFallback)
        // Extra last-resort free route from xKiro catalog in case both free models hit quota simultaneously
        candidates.add(DanikPrefs.EXTRA_BACKUP_FREE_MODEL)

        val errors = ArrayList<String>()
        for (model in candidates) {
            if (isCancelled()) throw ModelFailException(0, "Отменено")
            try {
                val reply = doSingleModel(model, messages, isCancelled, registerCall, onPartial)
                if (reply.isNotBlank()) {
                    if (model == pPrimary) prefs.primaryCooldownUntil = 0L
                    return reply
                }
            } catch (e: ModelFailException) {
                val safeM = e.message.replace(prefs.apiKey, "***")
                errors.add("$model [${e.code}] ${safeM.take(110)}")
                if (model == pPrimary && (e.quotaOrRate || e.code in intArrayOf(429, 500, 502, 503, 504))) {
                    // Remember quota exhausted for 5 minutes so subsequent messages don't wait on 503
                    prefs.primaryCooldownUntil = System.currentTimeMillis() + 5 * 60 * 1000L
                }
                if (e.code == 401 || e.code == 403) {
                    throw ModelFailException(
                        e.code,
                        "Даник: встроенный ключ API не прошёл проверку (ошибка ${e.code}). Ключ уже отозван или у него закончился доступ — его нужно обновить в коде приложения и пересобрать APK. Но танцы, погода, заметки и управление телефоном работают и без этого! 🔑"
                    )
                }
            } catch (e: Exception) {
                if (isCancelled()) throw ModelFailException(0, "Отменено")
                val em = (e.localizedMessage ?: e.javaClass.simpleName).replace(prefs.apiKey, "***")
                errors.add("$model [сеть] $em")
            }
        }
        val detail = errors.joinToString("\n")
        throw ModelFailException(
            0,
            "Даник сейчас не достучался до облачного мозга (бесплатные линии временно заняты или нет сети) 😅 Но я всё равно работаю! Попроси «Станцуй», «Открой YouTube», «Включи фонарик», «Что в загрузках?» или «Таймер 1 минута» — это работает прямо на телефоне!\n\nПодробности: $detail"
        )
    }

    private fun doSingleModel(
        model: String,
        messages: JSONArray,
        isCancelled: () -> Boolean,
        registerCall: (Call) -> Unit,
        onPartial: (String) -> Unit
    ): String {
        val base = prefs.baseUrl.trim().trimEnd('/').ifBlank { DanikPrefs.DEFAULT_BASE_URL }
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val bodyJson = JSONObject().apply {
            put("model", model)
            put("messages", messages)
            put("stream", true)
            put("max_tokens", 1400)
        }.toString()

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer " + prefs.apiKey)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream, application/json")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))

        val call = client.newCall(reqBuilder.build())
        registerCall(call)
        val response = call.execute()

        response.use { resp ->
            if (resp.code !in 200..299) {
                val raw = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                val msg = (extractErrorText(raw) ?: raw.take(160)).replace(prefs.apiKey, "***")
                val quota = resp.code == 429 || resp.code == 503 || msg.contains("quota", true) || msg.contains("usage", true) || msg.contains("лимит", true)
                throw ModelFailException(resp.code, msg, quota)
            }
            val body = resp.body ?: throw ModelFailException(500, "Пустое тело ответа")
            val contentType = resp.header("Content-Type", "") ?: ""
            val sb = StringBuilder()

            if (contentType.contains("text/event-stream", true) || contentType.contains("stream", true)) {
                val source = body.source()
                while (!isCancelled()) {
                    val line = source.readUtf8Line() ?: break
                    val t = line.trim()
                    if (t.isEmpty() || t.startsWith(":")) continue
                    if (!t.startsWith("data:")) continue
                    val payload = t.removePrefix("data:").trim()
                    if (payload == "[DONE]") break
                    try {
                        val obj = JSONObject(payload)
                        if (obj.has("error") && !obj.isNull("error")) {
                            val em = errorObjectMessage(obj.opt("error"))
                            throw ModelFailException(200, em, true)
                        }
                        val piece = extractDeltaText(obj)
                        if (piece.isNotEmpty()) {
                            sb.append(piece)
                            onPartial(sb.toString())
                        }
                    } catch (mfe: ModelFailException) {
                        throw mfe
                    } catch (_: Exception) {
                        // Skip non-JSON keep-alive lines
                    }
                }
            } else {
                val raw = body.string()
                val obj = try { JSONObject(raw) } catch (_: Exception) { null }
                if (obj == null) {
                    // Maybe it was SSE but without proper Content-Type header
                    for (line in raw.lines()) {
                        val t = line.trim()
                        if (!t.startsWith("data:")) continue
                        val p = t.removePrefix("data:").trim()
                        if (p == "[DONE]") continue
                        try {
                            val jo = JSONObject(p)
                            if (jo.has("error") && !jo.isNull("error")) {
                                throw ModelFailException(200, errorObjectMessage(jo.opt("error")), true)
                            }
                            val piece = extractDeltaText(jo)
                            if (piece.isNotEmpty()) { sb.append(piece); onPartial(sb.toString()) }
                        } catch (mfe: ModelFailException) {
                            throw mfe
                        } catch (_: Exception) {}
                    }
                } else {
                    if (obj.has("error") && !obj.isNull("error")) {
                        throw ModelFailException(200, errorObjectMessage(obj.opt("error")), true)
                    }
                    val piece = extractDeltaText(obj)
                    if (piece.isNotEmpty()) { sb.append(piece); onPartial(sb.toString()) }
                }
            }

            if (sb.isBlank()) throw ModelFailException(200, "Пустой ответ от маршрута", true)
            return sb.toString()
        }
    }

    private fun extractDeltaText(obj: JSONObject): String {
        val choices = obj.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        val first = choices.optJSONObject(0) ?: return ""
        val node = first.optJSONObject("delta") ?: first.optJSONObject("message") ?: first
        val c = node.opt("content") ?: return ""
        return when (c) {
            is String -> c
            is JSONArray -> {
                val out = StringBuilder()
                for (i in 0 until c.length()) {
                    val part = c.optJSONObject(i)
                    val txt = part?.opt("text")
                    if (txt is String) out.append(txt)
                }
                out.toString()
            }
            else -> ""
        }
    }

    private fun extractErrorText(raw: String): String? {
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            if (obj.has("error")) errorObjectMessage(obj.opt("error")) else null
        } catch (_: Exception) {
            raw.take(160)
        }
    }

    private fun errorObjectMessage(err: Any?): String {
        return when (err) {
            is JSONObject -> {
                val m = err.opt("message")
                if (m is String && m.isNotBlank()) m else err.toString().take(140)
            }
            is String -> err
            else -> err?.toString()?.take(140) ?: "Неизвестная ошибка сервиса"
        }
    }
}
