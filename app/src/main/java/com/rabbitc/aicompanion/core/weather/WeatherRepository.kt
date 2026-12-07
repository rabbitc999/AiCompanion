package com.rabbitc.aicompanion.core.weather

import android.content.Context
import com.rabbitc.aicompanion.core.location.LocationRepository
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 天气开关 + 缓存。
 *
 * 默认关闭；开启的前提是位置也开着（否则不知道该查哪里）。和位置一样，prompt 只读缓存，
 * 不在发送消息时等网络：进聊天页 / 设置页时后台刷新，拿不到就注入「不知道」兜底。
 *
 * 依赖位置里的**城市中心坐标**，不读 GPS：发给 Open-Meteo 的只是城市级粗略坐标。
 */
object WeatherRepository {

    private const val PREFS = "weather"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PROMPT = "prompt"
    private const val KEY_CITY = "city"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val KEY_ATTEMPT_AT = "attempt_at"

    private val refreshing = AtomicBoolean(false)

    private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

    fun isEnabled(context: Context): Boolean =
        LocationRepository.isEnabled(context) && prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) clear(context)
    }

    /**
     * 组装 prompt 时读这个：同步、只读缓存。
     *
     * 开启但数据过期 / 没取到时返回 [WeatherPrompt.unknown]，让模型明确「不知道」，
     * 而不是靠常识编一个天气。
     */
    fun cachedPrompt(context: Context): String {
        if (!isEnabled(context)) return ""
        val store = prefs(context)
        val prompt = store.getString(KEY_PROMPT, "").orEmpty()
        val fetchedAt = store.getLong(KEY_FETCHED_AT, 0L)
        val usable = WeatherCachePolicy.isUsable(fetchedAt, System.currentTimeMillis())
        return if (prompt.isBlank() || !usable) WeatherPrompt.unknown() else prompt
    }

    /** 设置页开关下面那行说明。 */
    fun hint(context: Context): String {
        if (!LocationRepository.isEnabled(context)) return "先开启上面的位置，天气才知道问哪里"
        val store = prefs(context)
        if (!store.getBoolean(KEY_ENABLED, false)) {
            return "开启后会把城市中心坐标发给 Open-Meteo，查实况与 3 天预报"
        }
        val prompt = store.getString(KEY_PROMPT, "").orEmpty()
        val fetchedAt = store.getLong(KEY_FETCHED_AT, 0L)
        val attemptAt = store.getLong(KEY_ATTEMPT_AT, 0L)
        if (prompt.isBlank() || !WeatherCachePolicy.isUsable(fetchedAt, System.currentTimeMillis())) {
            return when {
                LocationRepository.cachedCityCenter(context) == null ->
                    "已开启，等定位到城市后会自动获取天气"
                attemptAt > 0L -> "已开启，暂时没取到天气，稍后会自动重试"
                else -> "已开启，正在获取天气…"
            }
        }
        val time = Instant.ofEpochMilli(fetchedAt).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)
        val city = store.getString(KEY_CITY, "").orEmpty()
        return if (city.isBlank()) {
            "AI 现在会知道天气（$time 更新）"
        } else {
            "AI 现在会知道${city}的天气（$time 更新）"
        }
    }

    /**
     * 后台刷新。
     *
     * [force] 用于用户刚打开开关：忽略 30 分钟节流立即取一次。
     * 请求失败不清旧缓存：30 分钟内的旧数据仍可用；超过 2 小时由 [cachedPrompt] 判过期。
     */
    suspend fun refresh(context: Context, force: Boolean = false) {
        if (!isEnabled(context)) return
        val now = System.currentTimeMillis()
        val store = prefs(context)
        val fetchedAt = store.getLong(KEY_FETCHED_AT, 0L)
        val attemptAt = store.getLong(KEY_ATTEMPT_AT, 0L)
        if (!force && !WeatherCachePolicy.shouldRefresh(fetchedAt, attemptAt, now)) return
        if (!refreshing.compareAndSet(false, true)) return
        try {
            // 先确认有城市中心再算「尝试过」：只是还没定位到城市时不该进入 5 分钟退避，
            // 否则刚打开定位再打开天气，会被上一次的「没城市」挡住。
            val center = LocationRepository.cachedCityCenter(context) ?: return
            store.edit().putLong(KEY_ATTEMPT_AT, now).apply()
            val snapshot = WeatherClient.fetch(
                latitude = center.latitude,
                longitude = center.longitude,
                city = center.city,
                now = now,
            ) ?: return
            store.edit()
                .putString(KEY_PROMPT, WeatherPrompt.render(snapshot))
                .putString(KEY_CITY, snapshot.city)
                .putLong(KEY_FETCHED_AT, snapshot.fetchedAt)
                .apply()
        } finally {
            refreshing.set(false)
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
