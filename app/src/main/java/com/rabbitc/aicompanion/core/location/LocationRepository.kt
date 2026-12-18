package com.rabbitc.aicompanion.core.location

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 位置开关 + 缓存。
 *
 * 默认关闭；开启时才请求权限并刷新。prompt 只读缓存，不在发送消息时等定位，
 * 免得用户点发送后卡 8 秒。缓存超过 24 小时就不再注入，避免「昨天的城市」冒充现在。
 *
 * 真正定位只在「活跃时刻」（进聊天页 / 打开位置插件）触发，并受 [LocationCachePolicy] 约束：
 * 成功定位后 2 小时内不再重走 GPS，失败后 5 分钟才重试。所以更新频率是每 2 小时一次，
 * 而不是每次组装 prompt 都动。刚打开开关时用 refresh(force = true) 绕过节流立即取一次。
 */
object LocationRepository {

    private const val PREFS = "location"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DESCRIPTION = "description"
    private const val KEY_UPDATED_AT = "updated_at"
    /** 上次尝试定位的时刻（含失败），用于 5 分钟退避；和成功时间分开，失败才不会反复空跑。 */
    private const val KEY_ATTEMPT_AT = "attempt_at"
    private const val KEY_CITY = "city"
    private const val KEY_CITY_LAT = "city_lat"
    private const val KEY_CITY_LON = "city_lon"
    /** 实际 GPS 坐标；城市中心点只用于天气等兜底，不能冒充用户位置。 */
    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_ACCURACY = "accuracy"
    private const val KEY_LOCATION_KIND = "location_kind"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) clear(context)
    }

    fun cachedDescription(context: Context): String {
        if (!isEnabled(context)) return ""
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (!LocationCachePolicy.isUsable(updatedAt, System.currentTimeMillis())) return ""
        return prefs.getString(KEY_DESCRIPTION, "").orEmpty()
    }

    /**
     * 插件用的结构化位置快照。全部来自 App 已有缓存，不在 prompt 组装时等定位。
     * `lat/lon` 是实际 GPS；`city_lat/city_lon` 只是离线反查到的城市中心，插件必须区分。
     */
    fun cachedLocationJson(context: Context): String {
        if (!isEnabled(context)) return buildJsonObject { put("has_location", false) }.toString()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (!LocationCachePolicy.isUsable(updatedAt, System.currentTimeMillis())) {
            return buildJsonObject { put("has_location", false) }.toString()
        }
        val lat = prefs.getString(KEY_LAT, null)?.toDoubleOrNull()
        val lon = prefs.getString(KEY_LON, null)?.toDoubleOrNull()
        val cityLat = prefs.getString(KEY_CITY_LAT, null)?.toDoubleOrNull()
        val cityLon = prefs.getString(KEY_CITY_LON, null)?.toDoubleOrNull()
        return buildJsonObject {
            put("has_location", true)
            put("description", prefs.getString(KEY_DESCRIPTION, "").orEmpty())
            put("city", prefs.getString(KEY_CITY, "").orEmpty())
            put("kind", prefs.getString(KEY_LOCATION_KIND, if (lat != null) "gps" else "city_center").orEmpty())
            put("updated_at", updatedAt)
            if (lat != null) put("lat", lat)
            if (lon != null) put("lon", lon)
            if (cityLat != null) put("city_lat", cityLat)
            if (cityLon != null) put("city_lon", cityLon)
            val accuracy = prefs.getFloat(KEY_ACCURACY, 0f)
            if (accuracy > 0f) put("accuracy_m", accuracy.toDouble())
        }.toString()
    }

    fun cachedUpdatedAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_UPDATED_AT, 0L)

    /**
     * 天气查询用的城市中心点（不是 GPS 坐标）。
     *
     * 只读缓存，不在这里触发定位：发送消息 / 组装 prompt 时不能卡 8 秒等 GPS。
     * 位置关闭、缓存过期或没有城市中心坐标时返回 null，天气侧会退回「不知道」兜底。
     */
    fun cachedCityCenter(context: Context): CityCenter? {
        if (!isEnabled(context)) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (!LocationCachePolicy.isUsable(updatedAt, System.currentTimeMillis())) return null
        val lat = prefs.getString(KEY_CITY_LAT, null)?.toDoubleOrNull() ?: return null
        val lon = prefs.getString(KEY_CITY_LON, null)?.toDoubleOrNull() ?: return null
        val city = prefs.getString(KEY_CITY, "").orEmpty()
        if (city.isBlank()) return null
        return CityCenter(city, lat, lon)
    }

    /**
     * 活跃时刻的定位刷新。
     *
     * 默认受 [LocationCachePolicy] 节流：2 小时内成功定位过就直接跳过，失败后 5 分钟才重试。
     * [force] 只在用户刚打开位置开关 / 刚授予权限时传 true，立即取一次，避免开完还要等 2 小时。
     *
     * 返回 `failure("2 小时内已定位")` 不是错误：调用方（进聊天页 / 插件页）都忽略结果，
     * 这里只是让语义明确——没真正请求不代表失败。
     */
    suspend fun refresh(context: Context, force: Boolean = false): Result<UserLocation> {
        if (!isEnabled(context)) return Result.failure(IllegalStateException("位置开关未开启"))
        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!LocationCachePolicy.shouldRefresh(
                updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L),
                attemptAt = prefs.getLong(KEY_ATTEMPT_AT, 0L),
                now = now,
                force = force,
            )
        ) {
            return Result.failure(IllegalStateException("2 小时内已定位"))
        }
        // 先记尝试时刻再请求：失败也要进入 5 分钟退避，不能每次进页面都空跑定位。
        prefs.edit().putLong(KEY_ATTEMPT_AT, now).apply()
        val provider = LocationProvider(context)
        if (!provider.hasPermission()) {
            return Result.failure(IllegalStateException("没有定位权限"))
        }
        val location = provider.current()
            ?: return Result.failure(IllegalStateException("暂时拿不到位置"))
        val resolved = withContext(Dispatchers.IO) {
            OfflineGeocoder.resolve(context, location.latitude, location.longitude)
        } ?: return Result.failure(IllegalStateException("附近没有可识别的地点"))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DESCRIPTION, resolved.describe())
            .putString(KEY_CITY, resolved.city)
            .putString(KEY_CITY_LAT, resolved.cityLat.toString())
            .putString(KEY_CITY_LON, resolved.cityLon.toString())
            .putString(KEY_LAT, location.latitude.toString())
            .putString(KEY_LON, location.longitude.toString())
            .putFloat(KEY_ACCURACY, location.accuracy)
            .putString(KEY_LOCATION_KIND, "gps")
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
        return Result.success(resolved)
    }

    fun hint(context: Context): String {
        if (!isEnabled(context)) return "已关闭定位权限"
        val cached = cachedDescription(context)
        return if (cached.isBlank()) {
            "已开启，正在获取位置…"
        } else {
            "AI知道你在$cached"
        }
    }

    private fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_DESCRIPTION)
            .remove(KEY_UPDATED_AT)
            .remove(KEY_ATTEMPT_AT)
            .remove(KEY_CITY)
            .remove(KEY_CITY_LAT)
            .remove(KEY_CITY_LON)
            .remove(KEY_LAT)
            .remove(KEY_LON)
            .remove(KEY_ACCURACY)
            .remove(KEY_LOCATION_KIND)
            .apply()
    }
}
