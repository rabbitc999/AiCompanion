package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoulFreshnessTest {

    private val now = 1_800_000_000_000L
    private val HOUR = 3600L * 1000

    private fun insight(
        dimension: String = "沟通方式",
        confidence: Double = 0.92,
        updatedAt: Long = now - HOUR,
        enabled: Boolean = true,
    ) = SoulInsightEntity(
        companionId = 1, dimension = dimension, description = "倾向于短句",
        confidence = confidence, enabled = enabled, updatedAt = updatedAt,
    )

    @Test
    fun `low confidence insight is not injected`() {
        assertFalse(SoulFreshness.usableForPrompt(insight(confidence = 0.84), now))
        assertTrue(SoulFreshness.usableForPrompt(insight(confidence = 0.85), now))
    }

    @Test
    fun `recent status expires after 24 hours`() {
        val fresh = insight(dimension = SoulFreshness.RECENT_DIMENSION, updatedAt = now - 2 * HOUR)
        val stale = insight(dimension = SoulFreshness.RECENT_DIMENSION, updatedAt = now - 25 * HOUR)
        assertTrue(SoulFreshness.usableForPrompt(fresh, now))
        assertFalse(SoulFreshness.usableForPrompt(stale, now))
        assertTrue(SoulFreshness.isStale(stale, now))
        assertFalse(SoulFreshness.isStale(insight(updatedAt = now - 25 * HOUR), now))
    }

    @Test
    fun `disabled insight is never injected`() {
        assertFalse(SoulFreshness.usableForPrompt(insight(enabled = false), now))
    }
}
