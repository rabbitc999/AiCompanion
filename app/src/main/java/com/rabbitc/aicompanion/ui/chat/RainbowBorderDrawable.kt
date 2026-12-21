package com.rabbitc.aicompanion.ui.chat

import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * 输入框彩虹跑马灯边框（参考 dsh-ui-rainbowspeak 的做法）。
 *
 * 在输入框卡片四周画一圈流动彩带：沿圆角矩形路径切成小段，每段一个色相，
 * 整体偏移随时间推进，看上去就是彩带绕着边框跑。用 PathMeasure 逐段画而不是
 * 用 LinearGradient 角度旋转，是因为 compileSdk 35 把 int 色渐变构造器隐藏了，
 * 剩下的 long[] 版要 API 34，而本应用 minSdk 26；逐段画在所有版本都稳。
 *
 * 颜色从主题强调色的色相派生（跟随主题），状态决定速度与颜色：
 * - 空闲：完全不画彩带，输入框就是普通背景，动画也停掉不空转；
 * - AI 生成中：1.2 秒一圈，增亮增饱和；
 * - 出错：红色快脉冲；
 * - 一轮完成：庆祝闪光一周期，结束后回调宿主恢复普通背景。
 * 优先级：错误 > 运行 > 庆祝 > 空闲。系统开启「减少动态效果」时只保留静态环。
 */
class RainbowBorderDrawable(
    private val context: Context,
    private val base: Drawable,
    accent: Int,
    private val strokeWidth: Float,
    private val cornerRadius: Float,
) : Drawable() {

    /** 庆祝闪光跑完一周期时回调宿主，让宿主还原输入框普通背景。 */
    var onCelebrateEnd: (() -> Unit)? = null

    /**
     * State 类。
     */
    enum class State(val periodMs: Long) {
        IDLE(4000L),
        GENERATING(1200L),
        ERROR(700L),
        CELEBRATE(900L),
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = this@RainbowBorderDrawable.strokeWidth
        strokeCap = Paint.Cap.ROUND
    }
    private val outline = Path()
    private val segment = Path()
    private val rect = RectF()
    private val measure = android.graphics.PathMeasure()
    private val baseHue = FloatArray(3)
    private val reduceMotion: Boolean

    private var length = 0f
    private var phase = 0f
    private var state = State.IDLE
    private var focused = false
    private var animator: ValueAnimator? = null

    init {
        Color.colorToHSV(accent, baseHue)
        reduceMotion = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    /**
     * onBoundsChange相关处理。
     *
     * @param bounds bounds
     */
    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        base.bounds = bounds
        val half = strokeWidth / 2f
        rect.set(
            bounds.left + half, bounds.top + half,
            bounds.right - half, bounds.bottom - half,
        )
        outline.reset()
        outline.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        measure.setPath(outline, false)
        length = measure.length
    }

    /** 切换会话状态；完成时传庆祝态，一周期后自动回到空闲。 */
    fun setState(newState: State) {
        if (state == newState && animator != null) return
        state = newState
        restartAnimator()
    }

    /** 聚焦时彩带增亮增饱和，失焦缓退。 */
    fun setFocused(value: Boolean) {
        if (focused == value) return
        focused = value
        invalidateSelf()
    }

    /**
     * restartAnimator相关处理。
     */
    private fun restartAnimator() {
        animator?.cancel()
        animator = null
        // 空闲态不画边框，也就没必要让动画在后台空转。
        if (state == State.IDLE) {
            phase = 0f
            invalidateSelf()
            return
        }
        if (reduceMotion) {
            phase = 0f
            invalidateSelf()
            if (state == State.CELEBRATE) finishCelebrate()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = state.periodMs
            repeatCount = if (state == State.CELEBRATE) 0 else ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { a ->
                phase = a.animatedValue as Float
                invalidateSelf()
            }
            if (state == State.CELEBRATE) {
                addListener(object : AnimatorListenerAdapter() {
                    /**
                     * onAnimationEnd相关处理。
                     *
                     * @param animation animation
                     */
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        finishCelebrate()
                    }
                })
            }
            start()
        }
    }

    /**
     * 庆祝态一周期结束：先落到空闲（这样 stop() 引发的 cancel 不会二次回调），
     * 再通知宿主把输入框背景还原成普通样式。
     */
    private fun finishCelebrate() {
        if (state != State.CELEBRATE) return
        state = State.IDLE
        onCelebrateEnd?.invoke()
    }

    /**
     * 颜色At相关处理。
     *
     * @param t t
     * @return Int 类型结果
     */
    private fun colorAt(t: Float): Int {
        val alpha = when (state) {
            State.IDLE -> (210 * 0.42f).toInt()
            State.GENERATING -> (210 * (0.85f + 0.15f * sin((phase * 2 * PI).toFloat()))).toInt()
            State.ERROR -> (210 * (0.65f + 0.35f * sin((phase * 2 * PI).toFloat()))).toInt()
            State.CELEBRATE -> (210 * (0.5f + 0.5f * sin((phase * PI).toFloat()))).toInt()
        }.toInt().coerceIn(0, 255)
        if (state == State.ERROR) {
            return Color.HSVToColor(alpha, floatArrayOf(0f, 0.85f, 0.65f))
        }
        val hue = (baseHue[0] + t * 360f + phase * 60f) % 360f
        val vivid = focused || state != State.IDLE
        return Color.HSVToColor(
            alpha,
            floatArrayOf(
                hue,
                if (vivid) 0.85f else 0.58f,
                if (vivid) 0.64f else 0.52f,
            ),
        )
    }

    /**
     * 绘制相关处理。
     *
     * @param canvas 画布
     */
    override fun draw(canvas: Canvas) {
        base.draw(canvas)
        // 静止状态只画底，不画彩带。
        if (state == State.IDLE || length <= 0f) return
        val offset = phase * length
        val step = length / SEGMENTS
        for (i in 0 until SEGMENTS) {
            val start = (i * step + offset) % length
            val end = start + step
            borderPaint.color = colorAt(i / SEGMENTS.toFloat())
            segment.reset()
            if (end <= length) {
                if (measure.getSegment(start, end, segment, true)) canvas.drawPath(segment, borderPaint)
            } else {
                if (measure.getSegment(start, length, segment, true)) canvas.drawPath(segment, borderPaint)
                segment.reset()
                if (measure.getSegment(0f, end - length, segment, true)) canvas.drawPath(segment, borderPaint)
            }
        }
    }

    /** 停止动画，页面销毁时调用，别让它在后台空转。 */
    fun stop() {
        animator?.cancel()
        animator = null
        invalidateSelf()
    }

    /**
     * 设置透明度。
     *
     * @param alpha 透明度
     */
    override fun setAlpha(alpha: Int) {
        borderPaint.alpha = alpha
    }

    /**
     * 设置颜色Filter。
     *
     * @param colorFilter 颜色滤镜
     */
    override fun setColorFilter(colorFilter: ColorFilter?) {
        borderPaint.colorFilter = colorFilter
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // Drawable.getOpacity 在 compileSdk 35 已废弃，但接口仍要求实现
    /**
     * 获取Opacity。
     * @return Int 类型结果
     */
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val SEGMENTS = 36
    }
}
