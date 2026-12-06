package com.rabbitc.aicompanion.ui.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 裁剪几何的口径测试。
 *
 * 这里锁死两件事：图片永远盖满裁剪框（否则导出的头像有空白角），
 * 以及缩放锚点下的图片内容不动（否则双指缩放时画面乱跑）。
 */
class CropGeometryTest {

    private companion object {
        const val W = 4000
        const val H = 3000
        const val SIDE = 600f
        const val CX = 250f
        const val CY = 400f
    }

    @Test
    fun `cover scale uses the tighter dimension`() {
        assertEquals(0.2f, CropGeometry.coverScale(W, H, SIDE), 0.0001f)
        assertEquals(0.2f, CropGeometry.coverScale(H, W, SIDE), 0.0001f)
    }

    @Test
    fun `clamp locks the tight dimension and limits the other`() {
        val base = CropGeometry.coverScale(W, H, SIDE)
        val t = CropGeometry.clamp(
            CropGeometry.Transform(base, offsetX = 9999f, offsetY = 9999f),
            W, H, SIDE,
        )
        assertEquals(100f, t.offsetX, 0.0001f)
        // 3000*0.2=600 刚好贴合；4000*0.2=800，横向可以挪 100
        assertEquals(0f, t.offsetY, 0.0001f)
    }

    @Test
    fun `clamp keeps image covering the square after dragging`() {
        val base = CropGeometry.coverScale(W, H, SIDE)
        val t = CropGeometry.clamp(
            CropGeometry.Transform(base * 2f, offsetX = 10_000f, offsetY = -10_000f),
            W, H, SIDE,
        )
        val halfW = W * t.scale / 2f
        val halfH = H * t.scale / 2f
        assertTrue(halfW + t.offsetX >= SIDE / 2f)
        assertTrue(halfW - t.offsetX >= SIDE / 2f)
        assertTrue(halfH + t.offsetY >= SIDE / 2f)
        assertTrue(halfH - t.offsetY >= SIDE / 2f)
    }

    @Test
    fun `zoom keeps the focal image content in place`() {
        val base = CropGeometry.coverScale(W, H, SIDE)
        val start = CropGeometry.Transform(base * 1.5f, offsetX = 30f, offsetY = -20f)
        val focalX = CX + 80f
        val focalY = CY - 60f
        val beforeX = CropGeometry.toImageX(focalX, start, CX, W)
        val beforeY = CropGeometry.toImageY(focalY, start, CY, H)

        val zoomed = CropGeometry.zoomAt(
            start,
            factor = 1.4f,
            focalX = focalX,
            focalY = focalY,
            centerX = CX,
            centerY = CY,
            bitmapWidth = W,
            bitmapHeight = H,
            side = SIDE,
            maxScale = base * 4f,
        )

        assertEquals(beforeX, CropGeometry.toImageX(focalX, zoomed, CX, W), 0.01f)
        assertEquals(beforeY, CropGeometry.toImageY(focalY, zoomed, CY, H), 0.01f)
        assertTrue(zoomed.scale > start.scale)
    }

    @Test
    fun `zoom never goes below cover scale or above the cap`() {
        val base = CropGeometry.coverScale(W, H, SIDE)
        val start = CropGeometry.Transform(base)
        val small = CropGeometry.zoomAt(start, 0.2f, CX, CY, CX, CY, W, H, SIDE, base * 4f)
        val big = CropGeometry.zoomAt(start, 20f, CX, CY, CX, CY, W, H, SIDE, base * 4f)
        assertEquals(base, small.scale, 0.0001f)
        assertEquals(base * 4f, big.scale, 0.0001f)
    }

    @Test
    fun `crop matrix maps the square exactly onto the target bitmap`() {
        val base = CropGeometry.coverScale(W, H, SIDE)
        val t = CropGeometry.clamp(
            CropGeometry.Transform(base * 1.2f, offsetX = 40f, offsetY = -30f),
            W, H, SIDE,
        )
        val cropLeft = CX - SIDE / 2f
        val cropTop = CY - SIDE / 2f
        val target = 256
        val m = CropGeometry.cropMatrix(t, cropLeft, cropTop, CX, CY, W, H, SIDE, target)

        fun map(x: Float, y: Float): Pair<Float, Float> =
            m[0] * ((x - (CX + t.offsetX - W * t.scale / 2f)) / t.scale) + m[2] to
                m[1] * ((y - (CY + t.offsetY - H * t.scale / 2f)) / t.scale) + m[3]

        val topLeft = map(cropLeft, cropTop)
        val bottomRight = map(cropLeft + SIDE, cropTop + SIDE)
        assertEquals(0f, topLeft.first, 0.01f)
        assertEquals(0f, topLeft.second, 0.01f)
        assertEquals(target.toFloat(), bottomRight.first, 0.01f)
        assertEquals(target.toFloat(), bottomRight.second, 0.01f)
    }
}
