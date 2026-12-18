package com.rabbitc.aicompanion.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 位置缓存的时间规则：和天气同步的 2 小时刷新、失败 5 分钟重试、24 小时可用期。 */
class LocationCachePolicyTest {

    private val now = 1_796_636_700_000L

    @Test
    fun `refresh interval aligns with weather at two hours`() {
        assertEquals(2L * 60 * 60 * 1000, LocationCachePolicy.REFRESH_MS)
        assertEquals(
            com.rabbitc.aicompanion.core.weather.WeatherCachePolicy.REFRESH_MS,
            LocationCachePolicy.REFRESH_MS,
        )
    }

    @Test
    fun `does not relocate within two hours of success`() {
        assertFalse(
            LocationCachePolicy.shouldRefresh(
                updatedAt = now - LocationCachePolicy.REFRESH_MS + 1,
                attemptAt = 0,
                now = now,
            ),
        )
    }

    @Test
    fun `relocates after two hours`() {
        assertTrue(
            LocationCachePolicy.shouldRefresh(
                updatedAt = now - LocationCachePolicy.REFRESH_MS,
                attemptAt = 0,
                now = now,
            ),
        )
    }

    @Test
    fun `failed attempt backs off five minutes`() {
        assertFalse(
            "失败后 5 分钟内不再空跑定位",
            LocationCachePolicy.shouldRefresh(
                updatedAt = 0,
                attemptAt = now - LocationCachePolicy.RETRY_MS + 1,
                now = now,
            ),
        )
        assertTrue(
            LocationCachePolicy.shouldRefresh(
                updatedAt = 0,
                attemptAt = now - LocationCachePolicy.RETRY_MS,
                now = now,
            ),
        )
    }

    @Test
    fun `force bypasses throttle after just opening switch`() {
        assertFalse(
            LocationCachePolicy.shouldRefresh(
                updatedAt = now - 60_000,
                attemptAt = now - 60_000,
                now = now,
            ),
        )
        assertTrue(
            LocationCachePolicy.shouldRefresh(
                updatedAt = now - 60_000,
                attemptAt = now - 60_000,
                now = now,
                force = true,
            ),
        )
    }

    @Test
    fun `never located always refreshes`() {
        assertTrue(
            LocationCachePolicy.shouldRefresh(updatedAt = 0, attemptAt = 0, now = now),
        )
    }

    @Test
    fun `cache usable within twenty four hours`() {
        assertTrue(LocationCachePolicy.isUsable(now - 60_000, now))
        assertTrue(LocationCachePolicy.isUsable(now - LocationCachePolicy.MAX_AGE_MS, now))
        assertFalse(LocationCachePolicy.isUsable(now - LocationCachePolicy.MAX_AGE_MS - 1, now))
        assertFalse("从没定位过不可用", LocationCachePolicy.isUsable(0, now))
    }

    @Test
    fun `clock rollback does not block refresh`() {
        assertTrue(
            "系统时间回拨时照常刷新，不卡在负间隔",
            LocationCachePolicy.shouldRefresh(
                updatedAt = now + 60_000,
                attemptAt = now + 60_000,
                now = now,
            ),
        )
    }
}
