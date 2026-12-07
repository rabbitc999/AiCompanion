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
    /** 有区县就用区县（更具体），没有就退回城市。 */
    fun describe(): String {
        if (district != null) { return district } else { return city }
    }
}
