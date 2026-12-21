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
 *
 * 本类只负责「采集并缓存 GPS」：坐标→城市/区县的反查、天气查询都已迁到
 * location-weather 插件（插件用 data/cities.json 自己反查，on_timer 拉天气）。
 * 缓存里的 lat/lon 是插件反查与 GPS 最近站的数据源，App 侧不再解释它们。
 */
object LocationRepository {

    private const val PREFS = "location"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_UPDATED_AT = "updated_at"
    /** 上次尝试定位的时刻（含失败），用于 5 分钟退避；和成功时间分开，失败才不会反复空跑。 */
    private const val KEY_ATTEMPT_AT = "attempt_at"
    /** 实际 GPS 坐标；插件据此反查城市/区县，App 侧只缓存不解释。 */
    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_ACCURACY = "accuracy"

    /**
     * 是否启用。
     * @param context 上下文
     */
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    /**
     * 设置启用状态。
     * @param context 上下文
     * @param enabled 是否启用
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) clear(context)
    }

    /**
     * 兼容旧 host_location() 的调用方：反查已迁到插件，App 侧不再产出位置描述，恒为空串。
     * 插件的 on_prompt 自己用缓存 GPS 反查并注入，不依赖这里。
     */
    fun cachedDescription(context: Context): String = ""

    /**
     * 插件用的结构化位置快照。全部来自 App 已有缓存，不在 prompt 组装时等定位。
     * `lat/lon` 是实际 GPS，供插件反查城市/区县与找地铁最近站；
     * `description`/`city` 保留字段但不再由 App 填充（插件自己算）。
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
        return buildJsonObject {
            put("has_location", lat != null && lon != null)
            put("description", "")
            put("city", "")
            put("kind", "gps")
            put("updated_at", updatedAt)
            if (lat != null) put("lat", lat)
            if (lon != null) put("lon", lon)
            val accuracy = prefs.getFloat(KEY_ACCURACY, 0f)
            if (accuracy > 0f) put("accuracy_m", accuracy.toDouble())
        }.toString()
    }

    /**
     * 读取缓存的更新时间。
     * @param context 上下文
     */
    fun cachedUpdatedAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_UPDATED_AT, 0L)

    /**
     * 活跃时刻的定位刷新。
     *
     * 默认受 [LocationCachePolicy] 节流：2 小时内成功定位过就直接跳过，失败后 5 分钟才重试。
     * [force] 只在用户刚打开位置开关 / 刚授予权限时传 true，立即取一次，避免开完还要等 2 小时。
     *
     * 只采集并缓存 GPS，不再做坐标反查——城市/区县与天气由 location-weather 插件接管。
     * 返回 `failure("2 小时内已定位")` 不是错误：调用方都忽略结果，这里只是让语义明确。
     */
    suspend fun refresh(context: Context, force: Boolean = false): Result<Unit> {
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
        val location = withContext(Dispatchers.IO) { provider.current() }
            ?: return Result.failure(IllegalStateException("暂时拿不到位置"))
        prefs.edit()
            .putString(KEY_LAT, location.latitude.toString())
            .putString(KEY_LON, location.longitude.toString())
            .putFloat(KEY_ACCURACY, location.accuracy)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
        return Result.success(Unit)
    }

    /**
     * 生成提示文案。
     * @param context 上下文
     */
    fun hint(context: Context): String {
        if (!isEnabled(context)) return "已关闭定位权限"
        val updatedAt = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_UPDATED_AT, 0L)
        return if (!LocationCachePolicy.isUsable(updatedAt, System.currentTimeMillis())) {
            "已开启，正在获取位置…"
        } else {
            "已开启，AI 会在聊天时知道你的位置"
        }
    }

    /**
     * 清空。
     * @param context 上下文
     */
    private fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_UPDATED_AT)
            .remove(KEY_ATTEMPT_AT)
            .remove(KEY_LAT)
            .remove(KEY_LON)
            .remove(KEY_ACCURACY)
            .apply()
    }
}
