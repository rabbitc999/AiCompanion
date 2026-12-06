package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodCurveTest {

    private val profile = MoodProfile.from("{}")

    @Test
    fun `只画最近二十四小时`() {
        val now = 10_000_000L
        val old = MoodEventEntity(
            companionId = 1, at = now - 25L * 3600_000, v = -0.9, a = 0.8, tension = 0.5,
        )
        val recent = MoodEventEntity(
            companionId = 1, at = now - 3600_000, v = 0.6, a = 0.4, tension = 0.1,
        )
        val curve = MoodCurve.from(listOf(old, recent), profile, now)
        assertEquals(2, curve.points.size) // 一条事件 + 当前点
        assertFalse(curve.points.any { it.at == old.at })
        assertTrue(curve.points.any { it.at == recent.at })
    }

    @Test
    fun `抽稀保住极值不抹平急跌`() {
        val points = (0 until 100).map { i ->
            val v = if (i == 50) -0.9 else kotlin.math.sin(i / 8.0) * 0.4
            MoodPoint(at = i.toLong(), v = v, label = "点$i")
        }
        val curve = MoodCurve(points)
        val sampled = curve.downsampled(maxPoints = 20)
        assertTrue(sampled.size <= 20)
        assertTrue(sampled.any { it.label == "点50" })
        assertEquals(-0.9, sampled.minOf { it.v }, 0.0001)
    }
}
