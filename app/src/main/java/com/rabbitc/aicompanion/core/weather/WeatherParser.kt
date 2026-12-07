package com.rabbitc.aicompanion.core.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Open-Meteo 返回 JSON → [WeatherSnapshot]。
 *
 * 纯 JVM，不依赖 Android，单测直接喂固定 JSON；缺字段时尽量降级而不是整条丢弃
 * （例如没有降水概率就省略，没有风速就省略风力），只有「当前温度 / 天气码」缺失才返回 null。
 */
object WeatherParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String, city: String, fetchedAt: Long): WeatherSnapshot? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val current = runCatching { root["current"]?.jsonObject }.getOrNull() ?: return null
        val code = current.int("weather_code") ?: return null
        val temperature = current.num("temperature_2m") ?: return null

        val now = WeatherNow(
            code = code,
            temperature = temperature,
            apparent = current.num("apparent_temperature"),
            humidity = current.num("relative_humidity_2m")?.roundToInt(),
            windSpeed = current.num("wind_speed_10m"),
            windDirection = current.num("wind_direction_10m")?.roundToInt(),
        )
        val days = runCatching { root["daily"]?.jsonObject }.getOrNull()
            ?.let { parseDays(it) }
            .orEmpty()
        val zone = root.str("timezone").orEmpty().ifBlank { "Asia/Shanghai" }
        return WeatherSnapshot(
            city = city,
            fetchedAt = fetchedAt,
            zoneId = zone,
            now = now,
            days = days,
        )
    }

    private fun parseDays(daily: JsonObject): List<WeatherDay> {
        val times = daily.strs("time")
        val codes = daily.nums("weather_code")
        val maxes = daily.nums("temperature_2m_max")
        val mins = daily.nums("temperature_2m_min")
        val probabilities = daily.nums("precipitation_probability_max")
        return times.indices.mapNotNull { index ->
            val date = times.getOrNull(index)
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: return@mapNotNull null
            val code = codes.getOrNull(index)?.roundToInt() ?: return@mapNotNull null
            val max = maxes.getOrNull(index) ?: return@mapNotNull null
            val min = mins.getOrNull(index) ?: return@mapNotNull null
            WeatherDay(
                date = date,
                code = code,
                max = max,
                min = min,
                precipitationProbability = probabilities.getOrNull(index)?.roundToInt(),
            )
        }
    }

    private fun JsonObject.str(name: String): String? =
        runCatching { this[name]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun JsonObject.num(name: String): Double? =
        runCatching { this[name]?.jsonPrimitive?.doubleOrNull }.getOrNull()

    private fun JsonObject.int(name: String): Int? = num(name)?.roundToInt()

    private fun JsonObject.nums(name: String): List<Double?> =
        runCatching {
            this[name]?.jsonArray?.map { it.jsonPrimitive.doubleOrNull }
        }.getOrNull().orEmpty()

    private fun JsonObject.strs(name: String): List<String?> =
        runCatching {
            this[name]?.jsonArray?.map { it.jsonPrimitive.contentOrNull }
        }.getOrNull().orEmpty()
}
