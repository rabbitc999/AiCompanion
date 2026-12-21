package com.rabbitc.aicompanion.core.location

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 联网逆地理编码的结果：坐标 → 详细地址（街道 / 门牌 / 小区）。
 *
 * 和 location-weather 插件的离线反查不同：那边只给「城市 · 区县」；
 * 这里给到街道级，是为了让 AI 知道用户具体在哪，将来能查附近的公交 / 地铁。
 * **精确坐标只在用户显式打开「详细地址」后才发给服务商**，默认不发。
 */
data class DetailedAddress(
    val displayName: String,
    val road: String = "",
    val houseNumber: String = "",
    val neighbourhood: String = "",
    val suburb: String = "",
    val cityDistrict: String = "",
    val city: String = "",
) {
    /** 注入 prompt 的简短说法：省掉 displayName 里一长串行政层级和邮编。 */
    fun describe(): String = buildString {
        if (cityDistrict.isNotBlank()) append(cityDistrict)
        if (suburb.isNotBlank() && suburb != cityDistrict) append(suburb)
        if (neighbourhood.isNotBlank()) append(neighbourhood)
        if (road.isNotBlank()) append(road)
        if (houseNumber.isNotBlank()) append(houseNumber)
    }.ifBlank { displayName }
}

/**
 * Nominatim reverse 响应的解析（纯函数，方便单测）。
 *
 * 只取地址里的几个关键字段，不把整段 display_name 塞进 prompt——那串东西又长又重复，
 * 还带邮编 / 国家，模型读了容易跑偏。
 */
object DetailedAddressParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 解析。
     * @param raw 原始输入
     */
    fun parse(raw: String): DetailedAddress? {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val display = root["display_name"]?.jsonPrimitive?.content.orEmpty()
        if (display.isBlank()) return null
        val addr = root["address"] as? JsonObject ?: JsonObject(emptyMap())
        /**
         * 转换为字符串。
         * @param key 键名
         */
        fun str(key: String) = runCatching { addr[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        return DetailedAddress(
            displayName = display,
            road = str("road").ifBlank { str("pedestrian").ifBlank { str("footway") } },
            houseNumber = str("house_number"),
            neighbourhood = str("neighbourhood").ifBlank { str("residential") },
            suburb = str("suburb").ifBlank { str("town") },
            cityDistrict = str("city_district").ifBlank { str("district") },
            city = str("city").ifBlank { str("state_district").ifBlank { str("state") } },
        )
    }
}
