package com.rabbitc.aicompanion.core.soul

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 灵魂画像自动更新的触发口径。
 *
 * 这些断言防的是两件事：普通闲聊被当成「重要」而多花 Token；
 * 以及开关、冷却、每日上限失效导致连续请求。
 */
class SoulUpdatePolicyTest {

    @Test
    fun `any new memory makes the turn important`() {
        assertTrue(SoulUpdatePolicy.isImportant(1, false, false, 0))
    }

    @Test
    fun `relation or mood change alone makes the turn important`() {
        assertTrue(SoulUpdatePolicy.isImportant(0, true, false, 0))
        assertTrue(SoulUpdatePolicy.isImportant(0, false, true, 0))
    }

    @Test
    fun `six quiet turns fall back to an update`() {
        assertFalse(SoulUpdatePolicy.isImportant(0, false, false, 5))
        assertTrue(SoulUpdatePolicy.isImportant(0, false, false, 6))
    }

    @Test
    fun `switches and importance must all pass`() {
        val now = 1_000_000_000L
        assertFalse(SoulUpdatePolicy.canRun(false, true, true, now, 0L, 0))
        assertFalse(SoulUpdatePolicy.canRun(true, false, true, now, 0L, 0))
        assertFalse(SoulUpdatePolicy.canRun(true, true, false, now, 0L, 0))
        assertTrue(SoulUpdatePolicy.canRun(true, true, true, now, 0L, 0))
    }

    @Test
    fun `cooldown blocks back to back updates`() {
        val now = 10_000_000L
        val last = now - SoulUpdatePolicy.COOLDOWN_MS + 1
        assertFalse(SoulUpdatePolicy.canRun(true, true, true, now, last, 0))
        assertTrue(
            SoulUpdatePolicy.canRun(
                true, true, true, now, now - SoulUpdatePolicy.COOLDOWN_MS, 0,
            ),
        )
    }

    @Test
    fun `daily cap stops the last request`() {
        val now = 10_000_000L
        assertTrue(SoulUpdatePolicy.canRun(true, true, true, now, 0L, SoulUpdatePolicy.MAX_PER_DAY - 1))
        assertFalse(SoulUpdatePolicy.canRun(true, true, true, now, 0L, SoulUpdatePolicy.MAX_PER_DAY))
    }
}
