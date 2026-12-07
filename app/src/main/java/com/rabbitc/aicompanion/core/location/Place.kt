package com.rabbitc.aicompanion.core.location

/** 数据表里的一行：名称、国家/省份、纬度、经度、人口、别名。 */
data class Place(
    val name: String,
    val region: String,
    val lat: Double,
    val lon: Double,
    val aliases: String = "",
)

/** 反查结果。只保留行政区，不把精确坐标写进 prompt。 */
data class UserLocation(
    val city: String,
    val cityRegion: String,
    val district: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun describe(): String {
        if (district != null) { return district } else { return city }
    }

    /** 「北京市朝阳区」在城市已是「北京」时只留「朝阳区」。 */
    private fun shortDistrict(full: String): String {
        val prefix = "${city}市"
        return if (city.isNotBlank() && full.startsWith(prefix)) full.removePrefix(prefix) else full
    }
}
