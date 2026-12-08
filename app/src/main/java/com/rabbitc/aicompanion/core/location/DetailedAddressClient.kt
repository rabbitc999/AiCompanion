package com.rabbitc.aicompanion.core.location

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 联网逆地理编码（Nominatim / OpenStreetMap，免 API Key）。
 *
 * 隐私口径：**只有用户在设置里打开「详细地址」后才调用**，请求里带的是精确 GPS 坐标；
 * 关掉时这个方法根本不会被调用，精确坐标不出本机。城市 / 区县那套仍然走离线表，不发网络。
 *
 * Nominatim 免费但有频率限制（约 1 次/秒），这里只在用户手动开启位置时拉一次并缓存，
 * 不做后台轮询，不会触发限流。
 */
object DetailedAddressClient {

    private const val ENDPOINT = "https://nominatim.openstreetmap.org/reverse"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /** 拉一次详细地址；网络 / 解析失败返回 null，仓库侧保留旧缓存或退回离线描述。 */
    suspend fun reverse(latitude: Double, longitude: Double): DetailedAddress? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url(latitude, longitude))
                    // Nominatim 要求带可识别的 User-Agent，否则会 403
                    .header("User-Agent", "AiCompanion-Location/1.0")
                    .header("Accept-Language", "zh-CN")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    DetailedAddressParser.parse(response.body?.string().orEmpty())
                }
            }.getOrNull()
        }

    /** 单独抽出来方便单测校验：只发坐标 + zoom，不夹带其它信息。 */
    internal fun url(latitude: Double, longitude: Double): String {
        val lat = String.format(Locale.US, "%.6f", latitude)
        val lon = String.format(Locale.US, "%.6f", longitude)
        return "$ENDPOINT?lat=$lat&lon=$lon&format=jsonv2&zoom=18&addressdetails=1&accept-language=zh-CN"
    }
}
