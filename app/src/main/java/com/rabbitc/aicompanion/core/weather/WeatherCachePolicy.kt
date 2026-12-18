package com.rabbitc.aicompanion.core.weather

/**
 * 天气缓存的时间规则。
 *
 * 单独抽成纯函数是为了能单测：2 小时内不重复请求；请求失败 5 分钟后再试；
 * 超过 2 小时的数据当成「没有」，宁可说不知道，也不拿早上的天气冒充现在。
 *
 * 刷新期和数据可用期都定在 2 小时：进聊天页 / 打开位置插件时若距上次成功刷新不足 2 小时，
 * 直接复用缓存，不随每次 prompt 组装反复打 Open-Meteo。失败的短退避仍保留，免得网络一恢复
 * 还要再等满 2 小时。
 */
object WeatherCachePolicy {

    const val REFRESH_MS = 2L * 60 * 60 * 1000
    const val RETRY_MS = 5L * 60 * 1000
    const val MAX_AGE_MS = 2L * 60 * 60 * 1000

    fun isUsable(fetchedAt: Long, now: Long): Boolean =
        fetchedAt > 0L && now >= fetchedAt && now - fetchedAt <= MAX_AGE_MS

    fun shouldRefresh(fetchedAt: Long, attemptAt: Long, now: Long): Boolean {
        val fresh = fetchedAt > 0L && now >= fetchedAt && now - fetchedAt < REFRESH_MS
        if (fresh) return false
        return attemptAt <= 0L || now < attemptAt || now - attemptAt >= RETRY_MS
    }
}
