package com.rabbitc.aicompanion.core.mood

import org.junit.Assert.assertEquals
import org.junit.Test

class MoodBadgeTest {

    private fun state(v: Double, tension: Double = 0.0) = MoodState(
        at = 0, v = v, a = 0.5, tension = tension, why = "", cause = "",
    )

    @Test
    fun `没有状态按平静显示`() {
        val badge = MoodBadge.of(null)
        assertEquals(MoodGrade.CALM, badge.grade)
        assertEquals("平静", badge.label)
        assertEquals("平静", badge.detail)
    }

    @Test
    fun `正负越过阈值才分好差`() {
        assertEquals(MoodGrade.CALM, MoodBadge.of(state(0.19)).grade)
        assertEquals(MoodGrade.GOOD, MoodBadge.of(state(0.2)).grade)
        assertEquals(MoodGrade.BAD, MoodBadge.of(state(-0.2)).grade)
        assertEquals(MoodGrade.CALM, MoodBadge.of(state(-0.19)).grade)
    }

    @Test
    fun `张力顶住又偏负直接算差`() {
        assertEquals(MoodGrade.BAD, MoodBadge.of(state(-0.1, tension = 0.8)).grade)
        assertEquals(MoodGrade.CALM, MoodBadge.of(state(-0.1, tension = 0.6)).grade)
    }
}
