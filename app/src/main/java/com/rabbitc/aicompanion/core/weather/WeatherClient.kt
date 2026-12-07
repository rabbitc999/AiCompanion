package com.rabbitc.aicompanion.core.weather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Open-Meteo 当前天气 + 3 天预报。
 *
 * 为什么不用模型联网搜索：只有部分服务商支持、要手动开、延迟高，而且网页文本仍可能读错；
 * 天气是短事实，直接拿结构化数据最稳，也不用花模型调用费。
 *
 * 免 API Key；只把「城市中心」的粗略坐标发出去，精确 GPS 坐标不出本机。
 */
object WeatherClient {

    private const val ENDPOINT = "https://api.open-meteo.com/v1/forecast"
    private const val CURRENT =
        "temperature_2m,relative_humidity_2m,apparent_temperature,precipitation," +
            "weather_code,wind_speed_10m,wind_direction_10m"
    private const val DAILY =
        "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /** 拉一次天气；网络 / 解析失败返回 null，由仓库决定用旧缓存还是「不知道」兜底。 */
    suspend fun fetch(
        latitude: Double,
        longitude: Double,
        city: String,
        now: Long = System.currentTimeMillis(),
    ): WeatherSnapshot? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url(latitude, longitude))
                .header("User-Agent", "AiCompanion-Weather")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                WeatherParser.parse(response.body?.string().orEmpty(), city, now)
            }
        }.getOrNull()
    }

    /** 单独抽出来方便单测校验参数（尤其是 wind_speed_unit=ms，别让模型自己换单位）。 */
    internal fun url(latitude: Double, longitude: Double): String {
        val lat = String.format(Locale.US, "%.4f", latitude)
        val lon = String.format(Locale.US, "%.4f", longitude)
        return "$ENDPOINT?latitude=$lat&longitude=$lon" +
            "&current=$CURRENT&daily=$DAILY" +
            "&timezone=auto&forecast_days=3&wind_speed_unit=ms"
    }
}
