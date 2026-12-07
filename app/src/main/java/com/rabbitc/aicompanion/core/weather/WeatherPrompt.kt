package com.rabbitc.aicompanion.core.weather

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 把天气快照渲染成注入动态上下文的一段文字。
 *
 * 两个反幻觉细节：
 * 1. 块里带「数据获取于几点」，模型不会把今天的实况当成永久的；
 * 2. 块结尾明确写「没有的日期 / 城市就说不知道」，比只给数据更能压住它自由发挥。
 *
 * 渲染是纯函数，固定 [WeatherSnapshot] 就能单测，不需要起 Android。
 */
object WeatherPrompt {

    private const val SOURCE = "Open-Meteo"
    private val FETCHED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val MONTH_DAY = DateTimeFormatter.ofPattern("MM-dd")
    private val FALLBACK_ZONE = ZoneId.of("Asia/Shanghai")

    fun render(snapshot: WeatherSnapshot): String {
        val zone = runCatching { ZoneId.of(snapshot.zoneId) }.getOrDefault(FALLBACK_ZONE)
        val fetchedAt = Instant.ofEpochMilli(snapshot.fetchedAt).atZone(zone)
        val today = fetchedAt.toLocalDate()

        val sb = StringBuilder()
        sb.append("【天气】").append(snapshot.city)
            .append("（数据获取于 ").append(fetchedAt.format(FETCHED_AT))
            .append("，来源 ").append(SOURCE).append("）\n")

        val nowParts = ArrayList<String>(5)
        nowParts += WeatherText.describe(snapshot.now.code)
        nowParts += WeatherText.temperature(snapshot.now.temperature)
        snapshot.now.apparent?.let { nowParts += "体感 ${WeatherText.temperature(it)}" }
        snapshot.now.humidity?.let { nowParts += "湿度 $it%" }
        WeatherText.wind(snapshot.now.windDirection, snapshot.now.windSpeed)?.let { nowParts += it }
        sb.append("现在：").append(nowParts.joinToString("，")).append("\n")

        snapshot.days.forEach { day ->
            val label = when (day.date) {
                today -> "今天 ${day.date.format(MONTH_DAY)}"
                today.plusDays(1) -> "明天 ${day.date.format(MONTH_DAY)}"
                today.plusDays(2) -> "后天 ${day.date.format(MONTH_DAY)}"
                else -> day.date.format(MONTH_DAY)
            }
            val parts = ArrayList<String>(3)
            parts += WeatherText.describe(day.code)
            parts += WeatherText.range(day.min, day.max)
            day.precipitationProbability?.let { parts += "降水概率 $it%" }
            sb.append(label).append("：").append(parts.joinToString("，")).append("\n")
        }

        sb.append("天气只依据本块：本块没写的日期 / 城市就直说不知道，不要凭印象编。")
        return sb.toString().trim()
    }

    /**
     * 开了天气但这次没取到数据时的兜底。
     *
     * 比「什么都不注入」更能压幻觉：模型明确知道「现在没有天气数据」，
     * 而不是用常识补一个「今天应该挺冷的」。
     */
    fun unknown(): String =
        "【天气】这次没有取到实时天气（可能没网、没定位或城市未知）。" +
            "用户问天气时直说不知道，不要凭印象编。"
}
