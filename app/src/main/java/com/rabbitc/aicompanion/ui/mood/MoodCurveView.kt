package com.rabbitc.aicompanion.ui.mood

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.mood.MoodCurve
import com.rabbitc.aicompanion.ui.relation.CurveInterpolator

/**
 * 最近 24 小时的情绪曲线。
 *
 * 纵轴固定 −1..1，**不标小数**，只标「好 / 平 / 闷」三档：一旦出现小数点，
 * 用户就开始优化数字而不是聊天。横轴按事件顺序等距排（聊天是间断的，按真实时间会挤成竖线）。
 */
class MoodCurveView @JvmOverloads constructor(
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

    private var points: List<com.rabbitc.aicompanion.core.mood.MoodPoint> = emptyList()

    private val leftPad = dp(28f)
    private val bottomPad = dp(14f)
    private val topPad = dp(8f)

    /**
     * 设置数据。
     *
     * @param curve curve
     */
    fun setData(curve: MoodCurve) {
        points = curve.downsampled(maxPoints = 60)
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
        val chartLeft = leftPad
        val chartRight = width - dp(4f)
        val chartTop = topPad
        val chartBottom = height - bottomPad
        val chartH = chartBottom - chartTop
        if (chartH <= 0 || chartRight <= chartLeft) return

        /**
         * y相关处理。
         *
         * @param v v
         * @return Float 类型结果
         */
        fun y(v: Double): Float = chartBottom - ((v.coerceIn(-1.0, 1.0) + 1) / 2).toFloat() * chartH

        canvas.drawLine(chartLeft, y(0.0), chartRight, y(0.0), zeroPaint)
        canvas.drawText("好", dp(2f), y(0.8) + dp(3.5f), textPaint)
        canvas.drawText("平", dp(2f), y(0.0) + dp(3.5f), textPaint)
        canvas.drawText("闷", dp(2f), y(-0.8) + dp(3.5f), textPaint)

        if (points.isEmpty()) return
        if (points.size == 1) {
            canvas.drawCircle(chartRight - dp(4f), y(points[0].v), dp(3.5f), dotPaint)
            return
        }

        // 复用好感度曲线那套 Catmull-Rom：把 −1..1 映到 −100..100 再除回来
        val sampled = CurveInterpolator.interpolate(
            points.map { (it.v * 100).toInt() },
            CurveInterpolator.SAMPLES_PER_SEGMENT,
        )
        val path = Path()
        val chartWidth = chartRight - chartLeft
        sampled.forEachIndexed { i, pt ->
            val px = chartLeft + chartWidth * pt[0]
            val py = y((pt[1] / 100).toDouble())
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        // 末端偏负时染成警示色，但仍然是同一条曲线，不做「情绪仪表盘」
        linePaint.color = if (points.last().v < -0.3) {
            ContextCompat.getColor(context, R.color.qq_danger)
        } else {
            ThemeStyle.color(context, R.attr.mcAccent)
        }
        canvas.drawPath(path, linePaint)
        canvas.drawCircle(chartRight, y(points.last().v), dp(4f), dotPaint)
    }

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param v v
     * @return Float 类型结果
     */
    private fun dp(v: Float): Float = v * resources.displayMetrics.density
}
