package com.rabbitc.aicompanion.core.location

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 位置开关 + 缓存。
 *
 * 默认关闭；开启时才请求权限并刷新。prompt 只读缓存，不在发送消息时等定位，
 * 免得用户点发送后卡 8 秒。缓存超过 24 小时就不再注入，避免「昨天的城市」冒充现在。
 */
object LocationRepository {

    private const val PREFS = "location"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DESCRIPTION = "description"
    private const val KEY_UPDATED_AT = "updated_at"
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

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
        if (updatedAt <= 0L || System.currentTimeMillis() - updatedAt > MAX_AGE_MS) return ""
        return prefs.getString(KEY_DESCRIPTION, "").orEmpty()
    }

    fun cachedUpdatedAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_UPDATED_AT, 0L)

    suspend fun refresh(context: Context): Result<UserLocation> {
        if (!isEnabled(context)) return Result.failure(IllegalStateException("位置开关未开启"))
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
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
        return Result.success(resolved)
    }

    fun hint(context: Context): String {
        if (!isEnabled(context)) return "默认关闭，开启后会请求定位权限"
        val cached = cachedDescription(context)
        return if (cached.isBlank()) {
            "已开启，正在获取位置…"
        } else {
            "AI 现在会知道你在$cached"
        }
    }

    private fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_DESCRIPTION)
            .remove(KEY_UPDATED_AT)
            .apply()
    }
}
