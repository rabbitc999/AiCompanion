package com.rabbitc.aicompanion.ui.relation

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.relation.Affinity
import com.rabbitc.aicompanion.core.relation.AffinityCurve
import com.rabbitc.aicompanion.core.relation.AffinityTier

/**
 * 好感度曲线：从认识到现在，一条折线 + 按档位染色的底色。
 *
 * 画布的纵轴固定是 -100..100（**不做自适应缩放**）：
 * 自适应会让「涨了 3 分」和「涨了 80 分」看起来一样陡，用户判断不了自己现在在哪一档。
 * 横轴按时间等距排点（不按真实时间戳）——聊天是间断的，按时间排会把密集的一段挤成竖线。
 *
 * 只用 Canvas，不引图表库：一条折线不值得多一个依赖。
 */
class AffinityCurveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ThemeStyle.color(context, R.attr.mcAccent)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ThemeStyle.color(context, R.attr.mcAccentDeep)
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = ContextCompat.getColor(context, R.color.qq_line)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(10f)
        color = ContextCompat.getColor(context, R.color.qq_muted)
    }

    private var curve: AffinityCurve = AffinityCurve()
    private var points: List<com.rabbitc.aicompanion.core.relation.AffinityPoint> = emptyList()

    /** 左侧留给刻度文字。 */
    private val leftPad = dp(28f)
    private val bottomPad = dp(16f)
    private val topPad = dp(8f)

    /**
     * 设置数据。
     *
     * @param value 值
     */
    fun setData(value: AffinityCurve) {
        curve = value
        points = value.downsampled(maxPoints = 80)
        invalidate()
    }

    /**
     * 自定义绘制视图内容。
     * 继承 View 自绘以实现原生控件无法表达的效果。
     *
     * @param canvas 画布
     */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val chartLeft = leftPad
        val chartRight = w - dp(4f)
        val chartTop = topPad
        val chartBottom = h - bottomPad
        val chartH = chartBottom - chartTop
        if (chartH <= 0 || chartRight <= chartLeft) return

        /**
         * y相关处理。
         *
         * @param value 值
         * @return Float 类型结果
         */
        fun y(value: Int): Float {
            val t = (Affinity.clamp(value) - Affinity.MIN).toFloat() / (Affinity.MAX - Affinity.MIN)
            return chartBottom - t * chartH
        }

        // 档位底色：只画曲线覆盖到的几档，太多会花
        val tiers = curve.tiers()
        var idx = 0
        for (tier in AffinityTier.entries) {
            if (tier !in tiers) continue
            fillPaint.color = tierColor(tier, if (idx % 2 == 0) 26 else 14)
            val top = y(tier.to)
            val bottom = y(tier.from)
            canvas.drawRect(chartLeft, top, chartRight, bottom, fillPaint)
            idx++
        }

        // 零线
        canvas.drawLine(chartLeft, y(0), chartRight, y(0), zeroPaint)

        // 刻度：只标 4 个，密了看不清
        for (v in listOf(100, 0, -100)) {
            canvas.drawText(v.toString(), dp(2f), y(v) + dp(3.5f), textPaint)
        }

        if (points.isEmpty()) return

        if (points.size == 1) {
            // 单点：画个圆，不画线
            canvas.drawCircle(chartRight - dp(4f), y(points[0].value), dp(3.5f), dotPaint)
            return
        }

        // 平滑插值：用 Catmull-Rom 把散点连成连续曲线。
        // 直接 lineTo 会是一段段折线，尖角明显；用户要的是「关系是连续的」那种观感。
        val sampled = CurveInterpolator.interpolatePoints(points, CurveInterpolator.SAMPLES_PER_SEGMENT)
        val path = Path()
        val fillPath = Path()
        val width = chartRight - chartLeft
        sampled.forEachIndexed { i, pt ->
            val px = chartLeft + width * pt[0]
            val py = y(pt[1].toInt())
            if (i == 0) {
                path.moveTo(px, py)
                fillPath.moveTo(px, chartBottom)
                fillPath.lineTo(px, py)
            } else {
                path.lineTo(px, py)
                fillPath.lineTo(px, py)
            }
        }
        fillPath.lineTo(chartRight, chartBottom)
        fillPath.close()

        // 渐变填充：从线的位置淡到底部
        fillPaint.shader = LinearGradient(
            0f, chartTop, 0f, chartBottom,
            intArrayOf(
                withAlpha(ThemeStyle.color(context, R.attr.mcAccent), 70),
                withAlpha(ThemeStyle.color(context, R.attr.mcAccent), 0),
            ),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(fillPath, fillPaint)
        fillPaint.shader = null

        canvas.drawPath(path, linePaint)

        // 端点：起点半透明、终点实心加一圈白，强调「现在」
        val startY = y(sampled.first()[1].toInt())
        val endY = y(sampled.last()[1].toInt())
        canvas.drawCircle(chartLeft, startY, dp(3f), dotPaint.apply { alpha = 120 })
        dotPaint.alpha = 255
        val endX = chartRight
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = ContextCompat.getColor(context, R.color.qq_card)
        }
        canvas.drawCircle(endX, endY, dp(6f), halo)
        canvas.drawCircle(endX, endY, dp(4f), dotPaint)
    }

    /**
     * tier颜色相关处理。
     *
     * @param tier tier
     * @param alpha 透明度
     * @return Int 类型结果
     */
    private fun tierColor(tier: AffinityTier, alpha: Int): Int {
        // 敌意 / 冷淡走警示色、陌生走灰，其余档位跟主色走：换配色时曲线也跟着变
        val base = when (tier) {
            AffinityTier.HOSTILE, AffinityTier.COLD -> ContextCompat.getColor(context, R.color.qq_danger)
            AffinityTier.STRANGER -> ContextCompat.getColor(context, R.color.qq_muted)
            else -> ThemeStyle.color(context, R.attr.mcAccent)
        }
        return withAlpha(base, alpha)
    }

    /**
     * with透明度相关处理。
     *
     * @param color 颜色
     * @param alpha 透明度
     * @return Int 类型结果
     */
    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param v v
     * @return Float 类型结果
     */
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
