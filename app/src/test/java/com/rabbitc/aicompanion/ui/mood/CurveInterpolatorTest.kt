package com.rabbitc.aicompanion.ui.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 情绪曲线插值：平滑但要**如实**。
 *
 * 平滑不能把数据画错。所以这里钉死两条：
 * 1. **经过每一个原始点**——曲线在节点处必须等于实际采样值；
 * 2. **不越界**——Catmull-Rom 在急转处会 overshoot，不能把 -95 画到 -105。
 */
class CurveInterpolatorTest {

    @Test
    fun `empty input yields empty output`() {
        assertTrue(CurveInterpolator.interpolate(emptyList()).isEmpty())
    }

    @Test
    fun `single point is returned as is`() {
        val out = CurveInterpolator.interpolate(listOf(42))
        assertEquals(1, out.size)
        assertEquals(0f, out[0][0], 1e-4f)
        assertEquals(42f, out[0][1], 1e-4f)
    }

    @Test
    fun `curve passes through every original point`() {
        val values = listOf(-80, 45, -20, 78, 62)
        val samples = CurveInterpolator.interpolate(values, samplesPerSegment = 8)
        val n = values.size

        for (i in 0 until n) {
            val targetX = i.toFloat() / (n - 1)
            val hit = samples.minByOrNull { kotlin.math.abs(it[0] - targetX) }!!
            assertEquals("第 $i 个点没落在曲线上", values[i].toFloat(), hit[1], 0.6f)
        }
    }

    @Test
    fun `first and last sample are exact anchors`() {
        val values = listOf(-20, 0, 55)
        val samples = CurveInterpolator.interpolate(values, 6)
        assertEquals(0f, samples.first()[0], 1e-4f)
        assertEquals(-20f, samples.first()[1], 1e-3f)
        assertEquals(1f, samples.last()[0], 1e-4f)
        assertEquals(55f, samples.last()[1], 1e-3f)
    }

    @Test
    fun `curve never exceeds the value range`() {
        // 极端来回摆：Catmull-Rom 在这种输入下最容易冲过头
        val values = listOf(-100, 100, -100, 100, -100)
        val samples = CurveInterpolator.interpolate(values, 12)
        for (s in samples) {
            assertTrue("曲线冲出上界: ${s[1]}", s[1] <= 100.01f)
            assertTrue("曲线冲出下界: ${s[1]}", s[1] >= -100.01f)
        }
    }

    @Test
    fun `x values are monotonic and cover 0 to 1`() {
        val samples = CurveInterpolator.interpolate(listOf(10, 20, 30, 40), 8)
        for (i in 1 until samples.size) {
            assertTrue("x 必须单调递增", samples[i][0] >= samples[i - 1][0])
        }
        assertEquals(0f, samples.first()[0], 1e-4f)
        assertEquals(1f, samples.last()[0], 1e-4f)
    }

    @Test
    fun `smooth curve does not flatten a sharp drop`() {
        val samples = CurveInterpolator.interpolate(listOf(80, 80, 10, 10), 8)
        val minY = samples.minOf { it[1] }
        val maxY = samples.maxOf { it[1] }
        assertTrue("落差被抹平了: ${maxY - minY}", maxY - minY > 60f)
    }

    @Test
    fun `flat input stays flat`() {
        val samples = CurveInterpolator.interpolate(listOf(50, 50, 50, 50), 4)
        for (s in samples) {
            assertEquals("水平数据不该起伏", 50f, s[1], 0.01f)
        }
    }

    @Test
    fun `sample count matches expectation`() {
        val n = 4
        val per = 8
        val samples = CurveInterpolator.interpolate(List(n) { 10 }, per)
        assertEquals((n - 1) * per + 1, samples.size)
    }
}
