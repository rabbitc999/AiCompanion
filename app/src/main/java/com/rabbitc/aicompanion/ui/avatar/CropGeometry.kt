package com.rabbitc.aicompanion.ui.avatar

import kotlin.math.max

/**
 * 头像裁剪的纯几何计算，不依赖 Android View / Bitmap，方便单测。
 *
 * 约定：图片中心画在 `center + offset`，缩放为 [Transform.scale]；
 * 裁剪框是一个边长 [side] 的正方形，中心在 `(centerX, centerY)`。
 * 无论怎么拖、怎么缩，图片都必须盖满这个正方形——否则导出的头像会出现空白角。
 */
object CropGeometry {

    /** 缩放 + 平移。offset 是图片中心相对裁剪框中心的位移（view 像素）。 */
    data class Transform(
        val scale: Float = 1f,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
    )

    /** 刚好让图片盖住裁剪框的缩放，也就是允许的最小缩放。 */
    fun coverScale(bitmapWidth: Int, bitmapHeight: Int, side: Float): Float {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || side <= 0f) return 1f
        return max(side / bitmapWidth, side / bitmapHeight)
    }

    /**
     * 把位移夹回合法范围：图片任意一边都不许缩进裁剪框内。
     * 最小缩放时某一维刚好贴合，那个方向的范围就是 0，于是自动锁死居中。
     */
    fun clamp(t: Transform, bitmapWidth: Int, bitmapHeight: Int, side: Float): Transform {
        val maxX = max(0f, (bitmapWidth * t.scale - side) / 2f)
        val maxY = max(0f, (bitmapHeight * t.scale - side) / 2f)
        return t.copy(
            offsetX = t.offsetX.coerceIn(-maxX, maxX),
            offsetY = t.offsetY.coerceIn(-maxY, maxY),
        )
    }

    /**
     * 以 `(focalX, focalY)` 为锚点缩放：锚点下的那一点图片内容保持不动。
     *
     * 推导：图片中心在 `center + offset`，锚点相对中心的向量除以 scale 就是对应的图片坐标；
     * 新 scale 下要让同一个图片坐标仍落在锚点上，就反解出新的 offset，再夹回合法范围。
     */
    fun zoomAt(
        t: Transform,
        factor: Float,
        focalX: Float,
        focalY: Float,
        centerX: Float,
        centerY: Float,
        bitmapWidth: Int,
        bitmapHeight: Int,
        side: Float,
        maxScale: Float,
    ): Transform {
        val minScale = coverScale(bitmapWidth, bitmapHeight, side)
        val next = (t.scale * factor).coerceIn(minScale, maxOf(minScale, maxScale))
        val ratio = if (t.scale <= 0f) 1f else next / t.scale
        val dx = focalX - centerX
        val dy = focalY - centerY
        return clamp(
            t.copy(
                scale = next,
                offsetX = focalX - centerX - (dx - t.offsetX) * ratio,
                offsetY = focalY - centerY - (dy - t.offsetY) * ratio,
            ),
            bitmapWidth,
            bitmapHeight,
            side,
        )
    }

    /**
     * 「图片像素 -> 目标方图像素」的矩阵参数 `[scaleX, scaleY, translateX, translateY]`。
     *
     * 目标方图是 [targetSize] 见方，裁剪框在 view 里的左上角是 `(cropLeft, cropTop)`：
     * `target = (view - cropLeft) * (targetSize / side)`。X/Y 共用同一个 scale，不会拉伸图片。
     */
    fun cropMatrix(
        t: Transform,
        cropLeft: Float,
        cropTop: Float,
        centerX: Float,
        centerY: Float,
        bitmapWidth: Int,
        bitmapHeight: Int,
        side: Float,
        targetSize: Int,
    ): FloatArray {
        val k = targetSize / side
        val imageLeft = centerX + t.offsetX - bitmapWidth * t.scale / 2f
        val imageTop = centerY + t.offsetY - bitmapHeight * t.scale / 2f
        return floatArrayOf(t.scale * k, t.scale * k, (imageLeft - cropLeft) * k, (imageTop - cropTop) * k)
    }

    /** 把 view 坐标换算成图片坐标，单测用来验证「锚点不动」。 */
    fun toImageX(viewX: Float, t: Transform, centerX: Float, bitmapWidth: Int): Float =
        (viewX - centerX - t.offsetX) / t.scale + bitmapWidth / 2f

    /** 同 [toImageX]，只是 Y 方向。 */
    fun toImageY(viewY: Float, t: Transform, centerY: Float, bitmapHeight: Int): Float =
        (viewY - centerY - t.offsetY) / t.scale + bitmapHeight / 2f
}
