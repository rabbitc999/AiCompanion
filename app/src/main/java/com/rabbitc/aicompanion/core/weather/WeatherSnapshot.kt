package com.rabbitc.aicompanion.core.weather

import java.time.LocalDate

/**
 * 一次天气快照：实况 + 未来几天预报。
 *
 * 字段刻意只留 prompt 真正会用到的：温度、体感、湿度、天气码、风速风向、降水概率。
 * 风速统一用 m/s（请求 Open-Meteo 时指定 `wind_speed_unit=ms`），由客户端换算成「几级」，
 * 不把换算交给模型。
 */
data class WeatherNow(
    val code: Int,
    val temperature: Double,
    val apparent: Double? = null,
    val humidity: Int? = null,
    val windSpeed: Double? = null,
    val windDirection: Int? = null,
)

data class WeatherDay(
    val date: LocalDate,
    val code: Int,
    val max: Double,
    val min: Double,
    val precipitationProbability: Int? = null,
)

/**
 * 天气快照。
 *
 * [fetchedAt] 是客户端拿到数据的时间，不是接口里的观测时间：prompt 里展示「数据获取于」，
 * 数据太旧时宁可不注入，避免拿昨天的天气冒充现在。
 * [zoneId] 用接口返回的城市时区，用来算「今天 / 明天 / 后天」。
 */
data class WeatherSnapshot(
    val city: String,
    val fetchedAt: Long,
    val zoneId: String,
    val now: WeatherNow,
    val days: List<WeatherDay> = emptyList(),
)
