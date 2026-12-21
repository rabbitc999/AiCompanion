package com.rabbitc.aicompanion.ui.mood

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.mood.MoodGrade
import com.rabbitc.aicompanion.core.theme.ThemeStyle

/**
 * 心情圆脸：聊天设置里的心情卡、心情详情页共用。
 *
 * 参考用户给的样图做成一个圆脸 + 两只眼睛 + 一张嘴，嘴型随档位变：
 * 好 = 上扬笑脸，平 = 一条横线，差 = 下垂嘴。颜色也随档位走
 * （好=主题强调色 / 平=主题强调色 / 差=危险红），换配色主题时跟着变。
 *
 * 纯展示，不接收点击；档位由 [MoodGrade] 传入，View 不认识 v/a 这些数值。
 */
class MoodFaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var grade: MoodGrade = MoodGrade.CALM

    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val featurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, R.color.white)
        strokeCap = Paint.Cap.ROUND
    }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.white)
    }

    /**
     * 设置Grade。
     *
     * @param value 值
     */
    fun setGrade(value: MoodGrade) {
        if (grade == value) return
        grade = value
        invalidate()
    }

    /**
     * 测量视图自身尺寸。
     * 需要精确控制比例尺寸时覆写。
     *
     * @param widthSpec 宽度Spec
     * @param heightSpec 高度Spec
     */
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val size = minOf(
            MeasureSpec.getSize(widthSpec),
            MeasureSpec.getSize(heightSpec),
        ).coerceAtLeast(dp(48f).toInt())
        setMeasuredDimension(size, size)
    }

    /**
     * 自定义绘制视图内容。
     * 继承 View 自绘以实现原生控件无法表达的效果。
     *
     * @param canvas 画布
     */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - dp(2f)
        if (r <= 0f) return

        facePaint.color = when (grade) {
            MoodGrade.BAD -> ContextCompat.getColor(context, R.color.qq_danger)
            MoodGrade.GOOD, MoodGrade.CALM -> ThemeStyle.color(context, R.attr.mcAccent)
        }
        canvas.drawCircle(cx, cy, r, facePaint)

        val eyeR = r * 0.11f
        val eyeDx = r * 0.38f
        val eyeDy = -r * 0.16f
        canvas.drawCircle(cx - eyeDx, cy + eyeDy, eyeR, eyePaint)
        canvas.drawCircle(cx + eyeDx, cy + eyeDy, eyeR, eyePaint)

        featurePaint.strokeWidth = maxOf(dp(3f), r * 0.07f)
        val mouthW = r * 0.46f
        // 差心情的嘴整体往下放一点：原来的下垂弧中间会顶到眼睛高度，看着别扭。
        // 同时收一点弧度，保证下移后仍是「往下撇」而不是把嘴画到眼睛上。
        val isBad = grade == MoodGrade.BAD
        val mouthY = r * if (isBad) 0.32f else 0.20f
        val bend = r * if (isBad) 0.14f else 0.22f
        val path = Path()
        path.moveTo(cx - mouthW, cy + mouthY)
        when (grade) {
            MoodGrade.GOOD -> path.quadTo(cx, cy + mouthY + bend * 2, cx + mouthW, cy + mouthY)
            MoodGrade.CALM -> path.lineTo(cx + mouthW, cy + mouthY)
            MoodGrade.BAD -> path.quadTo(cx, cy + mouthY - bend * 2, cx + mouthW, cy + mouthY)
        }
        canvas.drawPath(path, featurePaint)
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
