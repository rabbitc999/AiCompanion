package com.rabbitc.aicompanion.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 时间分隔条的行为约定。
 *
 * 全部用「本地时区的固定时刻」构造，避免测试在不同时区跑出不同结果。
 */
class ChatTimeLabelsTest {

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // 2026-12-06 是周日
    private val now = at(2026, 12, 6, 15, 0)

    @Test
    fun `今天只显示时分`() {
        assertEquals("14:24", ChatTimeLabels.label(at(2026, 12, 6, 14, 24), now))
    }

    @Test
    fun `昨天加昨天前缀`() {
        assertEquals("昨天 16:30", ChatTimeLabels.label(at(2026, 12, 5, 16, 30), now))
    }

    @Test
    fun `一周内显示星期`() {
        // 12-03 是周四
        assertEquals("周四 23:00", ChatTimeLabels.label(at(2026, 12, 3, 23, 0), now))
    }

    @Test
    fun `超过一周显示月日`() {
        assertEquals("11月16日 16:00", ChatTimeLabels.label(at(2026, 11, 16, 16, 0), now))
    }

    @Test
    fun `跨年显示完整日期`() {
        assertEquals("2021年6月30日 17:00", ChatTimeLabels.label(at(2021, 6, 30, 17, 0), now))
    }

    @Test
    fun `第一条消息总是起一组`() {
        assertTrue(ChatTimeLabels.startsGroup(null, at(2026, 12, 6, 16, 30)))
    }

    @Test
    fun `五分钟内继续归入上一组`() {
        assertFalse(ChatTimeLabels.startsGroup(at(2026, 12, 6, 17, 0), at(2026, 12, 6, 17, 3)))
        // 刚好 5 分钟不算分段，必须「大于」
        assertFalse(ChatTimeLabels.startsGroup(at(2026, 12, 6, 17, 0), at(2026, 12, 6, 17, 5)))
    }

    @Test
    fun `超过五分钟另起一组`() {
        // 用户给的例子：16:30 → 17:00 分段；17:10 → 17:16 分段
        assertTrue(ChatTimeLabels.startsGroup(at(2026, 12, 6, 16, 30), at(2026, 12, 6, 17, 0)))
        assertTrue(ChatTimeLabels.startsGroup(at(2026, 12, 6, 17, 10), at(2026, 12, 6, 17, 16)))
    }
}
