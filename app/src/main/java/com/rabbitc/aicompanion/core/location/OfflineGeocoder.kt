package com.rabbitc.aicompanion.core.location

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 离线反查：把 GPS 坐标匹配到最近的城市 / 中国区县。
 *
 * 数据来自 assets/locations 下的城市 / 区县压缩表（AreaCity，GCJ-02），只做最近邻，
 * 不联网、不上传坐标；结果只取行政区名，精确坐标留在本机。
 */
object OfflineGeocoder {

    private const val CITY_ASSET = "locations/cities.json"
    private const val DISTRICT_ASSET = "locations/districts.json"
    private const val EARTH_RADIUS_KM = 6371.0

    /** 区县点位太远时宁可不写，避免把隔壁市写成「当前区县」。 */
    private const val DISTRICT_MAX_KM = 80.0

    @Volatile
    private var cities: List<Place>? = null

    @Volatile
    private var districts: List<Place>? = null

    fun resolve(context: Context, lat: Double, lon: Double): UserLocation? {
        val allCities = cities ?: load(context, CITY_ASSET).also { cities = it }
        if (allCities.isEmpty()) return null
        val city = nearest(allCities, lat, lon) ?: return null
        val allDistricts = districts ?: load(context, DISTRICT_ASSET).also { districts = it }
        val district = nearest(allDistricts, lat, lon)?.takeIf { it.second <= DISTRICT_MAX_KM }
        return UserLocation(
            city = city.first.name,
            cityRegion = city.first.region,
            district = district?.first?.name,
            cityLat = city.first.lat,
            cityLon = city.first.lon,
        )
    }

    /** 最近邻，返回 (地点, 距离 km)。 */
    internal fun nearest(places: List<Place>, lat: Double, lon: Double): Pair<Place, Double>? {
        var best: Place? = null
        var bestKm = Double.MAX_VALUE
        places.forEach { p ->
            val km = haversine(lat, lon, p.lat, p.lon)
            if (km < bestKm) {
                bestKm = km
                best = p
            }
        }
        return best?.let { it to bestKm }
    }

    internal fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_KM * asin(sqrt(a))
    }

    private fun load(context: Context, asset: String): List<Place> = runCatching {
        context.assets.open(asset).use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                parse(reader.readText())
            }
        }
    }.getOrDefault(emptyList())

    /** 单测直接喂一段原始 JSON，避免为了解析逻辑起 Android Context。 */
    internal fun parse(raw: String): List<Place> {
        val root = Json.parseToJsonElement(raw).jsonArray
        return root.mapNotNull { element ->
            val row = element.jsonArray
            if (row.size < 4) return@mapNotNull null
            val name = row[0].jsonPrimitive.content
            val region = row[1].jsonPrimitive.content
            val lat = row[2].jsonPrimitive.content.toDoubleOrNull() ?: return@mapNotNull null
            val lon = row[3].jsonPrimitive.content.toDoubleOrNull() ?: return@mapNotNull null
            val aliases = row.getOrNull(5)?.jsonPrimitive?.content.orEmpty()
            Place(name, region, lat, lon, aliases)
        }
    }
}
