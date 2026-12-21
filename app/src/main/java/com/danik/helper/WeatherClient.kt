package com.danik.helper

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object WeatherClient {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun getWeatherText(cityInput: String): String {
        val city = cityInput.trim().ifBlank { "Москва" }
        return try {
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=" +
                    URLEncoder.encode(city, "UTF-8") + "&count=1&language=ru&format=json"
            var geoRaw = httpGet(geoUrl) ?: return "Не смог достучаться до сервиса погоды 😔 Проверь интернет на телефоне!"
            var results = JSONObject(geoRaw).optJSONArray("results")
            if ((results == null || results.length() == 0) && city.length >= 4) {
                val stem = city.dropLast(1)
                val retryUrl = "https://geocoding-api.open-meteo.com/v1/search?name=" +
                        URLEncoder.encode(stem, "UTF-8") + "&count=1&language=ru&format=json"
                val retryRaw = httpGet(retryUrl)
                if (retryRaw != null) {
                    val r2 = JSONObject(retryRaw).optJSONArray("results")
                    if (r2 != null && r2.length() > 0) results = r2
                }
            }
            if (results == null || results.length() == 0) {
                return "Не нашёл город «$city» на карте мира 🌍 Попробуй назвать город точнее — например: «Погода в Сочи» или «Погода в Мехико»."
            }
            val first = results.optJSONObject(0) ?: return "Не нашёл координаты города «$city» 😕"
            val lat = first.optDouble("latitude", Double.NaN)
            val lon = first.optDouble("longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) return "У города «$city» не прочитались координаты 😕"

            val foundNameRaw = first.opt("name")
            val countryRaw = first.opt("country_code")
            val placeLabel = (if (foundNameRaw is String && foundNameRaw.isNotBlank()) foundNameRaw else city) +
                    (if (countryRaw is String && countryRaw.isNotBlank()) " ($countryRaw)" else "")

            val weatherUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,apparent_temperature,relative_humidity_2m,is_day,wind_speed_10m,weather_code" +
                    "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto"
            val wRaw = httpGet(weatherUrl) ?: return "Сервер погоды сейчас молчит 😔 Попробуй чуть позже!"
            val wObj = JSONObject(wRaw)
            val current = wObj.optJSONObject("current") ?: return "Получил странные данные погоды для $placeLabel 🤔"
            val daily = wObj.optJSONObject("daily")

            val temp = current.optDouble("temperature_2m", 0.0)
            val feels = current.optDouble("apparent_temperature", temp)
            val hum = current.optDouble("relative_humidity_2m", 0.0).roundToInt()
            val windKmh = current.optDouble("wind_speed_10m", 0.0)
            val windMs = (windKmh / 3.6).roundToInt()
            val code = current.optDouble("weather_code", 0.0).toInt()
            val isDay = current.optDouble("is_day", 1.0) == 1.0

            val maxArr = daily?.optJSONArray("temperature_2m_max")
            val minArr = daily?.optJSONArray("temperature_2m_min")
            val tMax = if (maxArr != null && maxArr.length() > 0) maxArr.optDouble(0, temp) else temp
            val tMin = if (minArr != null && minArr.length() > 0) minArr.optDouble(0, temp) else temp

            val (desc, emoji) = describeCode(code, isDay)
            val clothes = clothingTip(temp)

            "Погода в $placeLabel:\n" +
                    "$emoji Сейчас: $desc, ${temp.roundToInt()}°C (ощущается как ${feels.roundToInt()}°C)\n" +
                    "📈 Днём до ${tMax.roundToInt()}°C, минимум ${tMin.roundToInt()}°C\n" +
                    "💧 Влажность $hum%  •  🌬 Ветер ~$windMs м/с\n" +
                    clothes
        } catch (e: Exception) {
            "Пока не достал прогноз погоды (${e.localizedMessage ?: "ошибка сети"}). Проверь интернет или попробуй ещё раз через минуту 🌤"
        }
    }

    private fun httpGet(url: String): String? {
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return resp.body?.string()
        }
    }

    private fun describeCode(code: Int, isDay: Boolean): Pair<String, String> {
        val nightOrDayClear = if (isDay) "☀️" else "🌙"
        return when (code) {
            0 -> Pair("ясно", nightOrDayClear)
            1 -> Pair("преимущественно ясно", if (isDay) "🌤" else "🌙")
            2 -> Pair("переменная облачность", "⛅")
            3 -> Pair("пасмурно", "☁️")
            45, 48 -> Pair("туман", "🌫")
            51, 53, 55 -> Pair("лёгкая морось", "🌦")
            56, 57 -> Pair("ледяная морось", "🌧")
            61 -> Pair("небольшой дождь", "🌦")
            63 -> Pair("дождь", "🌧")
            65 -> Pair("сильный дождь", "🌧")
            66, 67 -> Pair("ледяной дождь", "🌧")
            71 -> Pair("небольшой снег", "🌨")
            73 -> Pair("снегопад", "❄️")
            75 -> Pair("сильный снегопад", "❄️")
            77 -> Pair("снежная крупа", "❄️")
            80 -> Pair("небольшие ливни", "🌦")
            81, 82 -> Pair("ливни", "🌧")
            85, 86 -> Pair("снежные ливни", "🌨")
            95 -> Pair("гроза", "⛈")
            96, 99 -> Pair("гроза с градом", "⛈")
            else -> Pair("переменчивая погода", "🌤")
        }
    }

    private fun clothingTip(t: Double): String {
        return when {
            t <= -10 -> "🧥 Даник советует: шапку и тёплую куртку, там реально мороз!"
            t <= 0 -> "🧣 Даник советует: тепло одеться, за окном минус!"
            t <= 10 -> "🧥 Даник советует: куртку или свитер — прохладно!"
            t <= 18 -> "👕 Даник советует: кофту с собой, свежо, но комфортно!"
            t <= 26 -> "😎 Даник советует: самая комфортная погода — гуляем в удовольствие!"
            else -> "🥤 Даник советует: жарковато, пей больше воды и ищи тень!"
        }
    }
}
