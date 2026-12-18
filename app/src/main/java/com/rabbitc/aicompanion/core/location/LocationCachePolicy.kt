package com.rabbitc.aicompanion.core.location

/**
 * 位置缓存的时间规则。
 *
 * 定位耗电且涉及隐私，不随每次 prompt 组装刷新：成功定位后 2 小时内复用缓存，
 * 只有进聊天页 / 打开位置插件这类「活跃时刻」才可能真正重走一次 GPS；失败后 5 分钟
 * 才允许重试，避免一直失败时每次进页面都空跑一遍定位。
 *
 * 和天气的 [com.rabbitc.aicompanion.core.weather.WeatherCachePolicy] 同一套节奏：
 * 数据可用期（24 小时）与刷新期（2 小时）分开——前者决定能不能注入 prompt，
 * 后者决定要不要真的发请求。抽成纯函数是为了单测不依赖 Android 和系统时钟。
 */
object LocationCachePolicy {

    /** 成功定位后多久内不再重复请求定位。 */
    const val REFRESH_MS = 2L * 60 * 60 * 1000

    /** 定位失败后多久才允许重试。 */
    const val RETRY_MS = 5L * 60 * 1000

    /** 超过这个年龄的缓存不再注入 prompt，避免「昨天的城市」冒充现在。 */
    const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    /** 缓存还新鲜、可以注入 prompt 吗。 */
    fun isUsable(updatedAt: Long, now: Long): Boolean =
        updatedAt > 0L && now >= updatedAt && now - updatedAt <= MAX_AGE_MS

    /**
     * 这次活跃时刻要不要真的重新定位。
     *
     * 2 小时内成功定位过就不动（省电 + 不打扰）；否则看失败退避：没试过、系统时间回拨、
     * 或距上次尝试超过 5 分钟才重试。[force] 由「刚打开位置开关」这类主动操作传入，绕过节流。
     */
    fun shouldRefresh(updatedAt: Long, attemptAt: Long, now: Long, force: Boolean = false): Boolean {
        if (force) return true
        val fresh = updatedAt > 0L && now >= updatedAt && now - updatedAt < REFRESH_MS
        if (fresh) return false
        return attemptAt <= 0L || now < attemptAt || now - attemptAt >= RETRY_MS
    }
}
