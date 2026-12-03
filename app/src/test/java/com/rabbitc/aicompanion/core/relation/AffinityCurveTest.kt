package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 好感度曲线：还原、抽稀、极值。
 *
 * 这里最容易写错的是**起点**——历史表只存变化，不补起点的话，
 * 曲线会看起来像「ta 一出生就对你 33 分」。
 */
class AffinityCurveTest {

    private fun pt(t: Long, v: Int, d: Int = 0, note: String = "") =
        AffinityPoint(at = t, value = v, delta = d, note = note)

    @Test
    fun `empty history yields a single current point`() {
        val c = AffinityCurve.from(emptyList(), current = 42)
        assertEquals(1, c.points.size)
        assertEquals(42, c.points.first().value)
        assertTrue("单点画不出曲线", c.isEmpty)
    }

    @Test
    fun `start point is inferred from the first delta`() {
        // 第一条记录：从 30 涨到 33
        val c = AffinityCurve.from(listOf(pt(100, 33, +3)), current = 33)
        assertEquals(2, c.points.size)
        assertEquals("起点应该是 30", 30, c.points.first().value)
        assertEquals("认识", c.points.first().note)
        assertEquals(33, c.points.last().value)
    }

    @Test
    fun `start point works for a drop too`() {
        val c = AffinityCurve.from(listOf(pt(100, 25, -5)), current = 25)
        assertEquals(30, c.points.first().value)
    }

    @Test
    fun `out of order history is sorted`() {
        val c = AffinityCurve.from(
            listOf(pt(300, 40, 5), pt(100, 30, 5), pt(200, 35, 5)),
            current = 40,
        )
        val times = c.points.map { it.at }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun `stale history is reconciled with current value`() {
        // 最后一条历史是 40，但实际是 45（手调过没记历史）
        val c = AffinityCurve.from(listOf(pt(100, 35, 5), pt(200, 40, 5)), current = 45)
        assertEquals("末端要追上当前值", 45, c.points.last().value)
    }

    @Test
    fun `net change measures first to last`() {
        val c = AffinityCurve.from(
            listOf(pt(1, 32, 2), pt(2, 40, 8), pt(3, 25, -15)),
            current = 25,
        )
        // 起点 30 -> 25 = -5
        assertEquals(-5, c.netChange)
    }

    @Test
    fun `peak and trough are found`() {
        val c = AffinityCurve.from(
            listOf(pt(1, 32, 2), pt(2, 80, 48), pt(3, 20, -60)),
            current = 20,
        )
        assertEquals(80, c.peak?.value)
        assertEquals(20, c.trough?.value)
    }

    @Test
    fun `downsampling keeps endpoints`() {
        val many = (1..200).map { pt(it.toLong(), 30 + it % 50, 1) }
        val c = AffinityCurve(many)
        val thin = c.downsampled(maxPoints = 20)
        assertTrue("抽稀后点数要明显减少", thin.size <= 60)
        assertEquals(many.first(), thin.first())
        assertEquals(many.last(), thin.last())
    }

    @Test
    fun `downsampling does not swallow a spike`() {
        // 中间一次急拉到 95，抽稀后必须还看得见
        val points = mutableListOf<AffinityPoint>()
        for (i in 1..200) points += pt(i.toLong(), 30)
        points[100] = pt(101, 95, 65)
        val thin = AffinityCurve(points).downsampled(maxPoints = 10)
        assertTrue("尖峰被抽稀抹掉了", thin.any { it.value == 95 })
    }

    @Test
    fun `downsampling is a no-op for short curves`() {
        val few = (1..5).map { pt(it.toLong(), 30 + it, 1) }
        assertEquals(few, AffinityCurve(few).downsampled(maxPoints = 60))
    }

    @Test
    fun `tiers lists every tier the curve passes through`() {
        val c = AffinityCurve.from(
            listOf(pt(1, -70, -100), pt(2, 50, 120), pt(3, 95, 45)),
            current = 95,
        )
        val tiers = c.tiers()
        assertTrue(tiers.contains(AffinityTier.HOSTILE))
        assertTrue(tiers.contains(AffinityTier.DEVOTED))
    }
}
