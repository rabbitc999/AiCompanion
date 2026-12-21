package com.rabbitc.aicompanion.ui.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle

/**
 * 「上传自己的头像」那一格：一个圆环 + 一张圆形照片（没有照片时是加号）。
 *
 * 为什么自己画而不用 ImageView：
 * ImageView / ShapeableImageView 会按位图自带的密度重新算一次缩放，而且把 drawable 的 bounds
 * 缓存在 view 上——第一次塞图时 view 的尺寸没变、布局没重跑，bounds 还是上一张图（24dp 的加号）的，
 * 于是照片被画成「环中间一个小点」；退出重进才会正常。
 * 这里在 onDraw 里按 view 的实时尺寸直接算矩形、直接 drawBitmap，画多大就是多大，
 * 不存在缓存，也不受 scaleType 影响。
 */
class AvatarSlotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** 要显示的照片（正方形）。null = 还没传图，画加号。 */
    var photo: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    /** 选中态：外圈画主色环。（不能叫 selected —— 会和 View.setSelected 撞签名） */
    var showRing: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density

    /** 环宽 2dp；环与照片之间留 4dp 空隙（和预设头像的选中态对齐）。 */
    private val ringWidth = 2f * density
    private val ringGap = 4f * density

    /** 加号图标 20dp。 */
    private val iconSize = 20f * density

    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringWidth
    }
    private val emptyRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = ContextCompat.getColor(context, R.color.qq_line)
    }
    private val plusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.qq_muted)
    }

    private val dst = RectF()

    /**
     * 测量视图自身尺寸。
     * 需要精确控制比例尺寸时覆写。
     *
     * @param widthMeasureSpec 宽度测量规格
     * @param heightMeasureSpec 高度测量规格
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (56 * density).toInt()
        setMeasuredDimension(
            resolveSize(size, widthMeasureSpec),
            resolveSize(size, heightMeasureSpec),
        )
    }

    /**
     * 自定义绘制视图内容。
     * 继承 View 自绘以实现原生控件无法表达的效果。
     *
     * @param canvas 画布
     */
    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(width, height) / 2f - ringWidth / 2f
        val photoRadius = outer - ringGap

        val bitmap = photo
        if (bitmap != null) {
            // 圆形照片：用 shader 把图铺进圆里，短边铺满、居中
            val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val diameter = photoRadius * 2f
            val scale = diameter / minOf(bitmap.width, bitmap.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(
                    cx - bitmap.width * scale / 2f,
                    cy - bitmap.height * scale / 2f,
                )
            }
            shader.setLocalMatrix(matrix)
            photoPaint.shader = shader
            canvas.drawCircle(cx, cy, photoRadius, photoPaint)
            photoPaint.shader = null
        } else {
            // 空位：细灰圈 + 加号
            canvas.drawCircle(cx, cy, photoRadius, emptyRingPaint)
            val half = iconSize / 2f
            canvas.drawLine(cx - half, cy, cx + half, cy, plusPaint)
            canvas.drawLine(cx, cy - half, cx, cy + half, plusPaint)
        }

        if (showRing) {
            ringPaint.color = ThemeStyle.color(context, R.attr.mcAccent)
            canvas.drawCircle(cx, cy, outer, ringPaint)
        }
    }

    init {
        // 这一格只有描边和位图，背景保持透明，别让父容器底色透出一块
        setBackgroundColor(Color.TRANSPARENT)
    }
}
