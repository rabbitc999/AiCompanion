package com.rabbitc.aicompanion.core.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 天气缓存的时间规则：2 小时刷新、失败 5 分钟重试、2 小时过期。 */
class WeatherCachePolicyTest {

    private val now = 1_796_636_700_000L

    @Test
    fun `refresh interval is two hours`() {
        assertEquals(2L * 60 * 60 * 1000, WeatherCachePolicy.REFRESH_MS)
    }

    @Test
    fun `data within two hours is usable`() {
        assertTrue(WeatherCachePolicy.isUsable(now - 60_000, now))
        assertTrue(WeatherCachePolicy.isUsable(now - WeatherCachePolicy.MAX_AGE_MS, now))
        assertFalse(WeatherCachePolicy.isUsable(now - WeatherCachePolicy.MAX_AGE_MS - 1, now))
        assertFalse("没有数据时不可用", WeatherCachePolicy.isUsable(0, now))
    }

    @Test
    fun `does not refresh within two hours`() {
        assertFalse(
            WeatherCachePolicy.shouldRefresh(
                fetchedAt = now - WeatherCachePolicy.REFRESH_MS + 1,
                attemptAt = 0,
                now = now,
            ),
        )
    }

    @Test
    fun `refreshes after two hours`() {
        assertTrue(
            WeatherCachePolicy.shouldRefresh(
                fetchedAt = now - WeatherCachePolicy.REFRESH_MS,
                attemptAt = 0,
                now = now,
            ),
        )
    }

    @Test
    fun `failed attempt backs off five minutes`() {
        assertFalse(
            WeatherCachePolicy.shouldRefresh(
                fetchedAt = 0,
                attemptAt = now - WeatherCachePolicy.RETRY_MS + 1,
                now = now,
            ),
        )
        assertTrue(
            WeatherCachePolicy.shouldRefresh(
                fetchedAt = 0,
                attemptAt = now - WeatherCachePolicy.RETRY_MS,
                now = now,
            ),
        )
    }
}
