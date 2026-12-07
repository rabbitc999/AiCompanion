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
    /**
     * 最近城市的**中心点**坐标（不是 GPS 坐标）。
     *
     * 天气服务需要坐标才能查，但把精确 GPS 发给第三方不合适；城市中心已经足够
     * 支撑「城市级天气」，所以只带这一份更粗的坐标。
     */
    val cityLat: Double = 0.0,
    val cityLon: Double = 0.0,
) {
    /** 有区县就用区县（更具体），没有就退回城市。 */
    fun describe(): String {
        if (district != null) { return district } else { return city }
    }
}

/** 天气查询用的城市中心点：城市名 + 粗略坐标。 */
data class CityCenter(
    val city: String,
    val latitude: Double,
    val longitude: Double,
)

