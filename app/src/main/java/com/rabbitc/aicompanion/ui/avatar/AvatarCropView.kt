package com.rabbitc.aicompanion.ui.avatar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * 头像裁剪区：正方形裁剪框 + 圆内实时预览。
 *
 * 不是直接裁一张方正图给你猜——框内画了一个内切圆，圆外的四角压上半透明阴影，
 * 所以你看到的就是最终圆形头像的样子（对应产品稿里「半透明圆形阴影 + 中间预览」）。
 * 图片本身可以单指拖动、双指缩放，[onCropChanged] 每次变换后回吐一张 256px 方图给外部预览。
 *
 * 之所以自己画而不用第三方裁剪库：项目不引额外依赖，而且圆形预览和方形裁剪必须共用同一套
 * 变换矩阵，分成两个控件很容易出现「预览和保存不一致」。
 */
class AvatarCropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** 导出方图的边长，和 AvatarLoader / UserAvatarStore 的 256px 对齐。 */
    var targetSize: Int = 256

    /** 每次变换后回调当前裁剪结果，view 生命周期内可能调用很多次。 */
    var onCropChanged: ((Bitmap) -> Unit)? = null

    private val density = resources.displayMetrics.density

    private var source: Bitmap? = null
    private var transform = CropGeometry.Transform()

    private val cropRect = RectF()
    private val matrix = Matrix()
    private val cornerPath = Path().apply { fillType = Path.FillType.EVEN_ODD }

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val outsidePaint = Paint().apply { color = 0x99000000.toInt() }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4D000000.toInt() }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 1.5f * density
    }
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 1.5f * density
    }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }

    private var mode = Mode.NONE
    private var lastX = 0f
    private var lastY = 0f
    private var pinchStartDistance = 1f
    private var pinchStartScale = 1f

    /**
     * Mode 类。
     */
    private enum class Mode { NONE, DRAG, PINCH }

    /** 载入图片并重置到居中、刚好铺满裁剪框的状态。 */
    fun setSource(bitmap: Bitmap) {
        source = bitmap
        reset()
    }

    /** 复位到初始居中状态（「复位」按钮用）。 */
    fun reset() {
        val bmp = source
        if (bmp == null || cropRect.width() <= 0f) return
        val side = cropRect.width()
        val base = CropGeometry.coverScale(bmp.width, bmp.height, side)
        transform = CropGeometry.clamp(
            CropGeometry.Transform(scale = base),
            bmp.width,
            bmp.height,
            side,
        )
        invalidate()
        emitCrop()
    }

    /** 按当前变换导出 256px 方图；图片还没加载好时返回 null。 */
    fun crop(): Bitmap? {
        val bmp = source ?: return null
        val side = cropRect.width()
        if (side <= 0f) return null

        val target = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        // 白底兜底：浮点取整时理论上不会露边，真露了也比黑边好看
        canvas.drawColor(Color.WHITE)
        val params = CropGeometry.cropMatrix(
            transform,
            cropRect.left,
            cropRect.top,
            cropRect.centerX(),
            cropRect.centerY(),
            bmp.width,
            bmp.height,
            side,
            targetSize,
        )
        matrix.reset()
        matrix.setScale(params[0], params[1])
        matrix.postTranslate(params[2], params[3])
        canvas.drawBitmap(bmp, matrix, bitmapPaint)
        return target
    }

    /**
     * 视图尺寸变化时重算内部几何参数。
     * 裁剪框等几何量依赖实际尺寸，尺寸变化必须同步更新。
     *
     * @param w 宽度
     * @param h 高度
     * @param oldw 变化前宽度
     * @param oldh 变化前高度
     */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pad = 24f * density
        val side = max(1f, min(w, h) - pad * 2f)
        val cx = w / 2f
        val cy = h / 2f
        cropRect.set(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
        if (source != null) reset()
    }

    /**
     * 自定义绘制视图内容。
     * 继承 View 自绘以实现原生控件无法表达的效果。
     *
     * @param canvas 画布
     */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = source ?: return
        if (cropRect.width() <= 0f) return

        val s = transform.scale
        val imageLeft = cropRect.centerX() + transform.offsetX - bmp.width * s / 2f
        val imageTop = cropRect.centerY() + transform.offsetY - bmp.height * s / 2f
        matrix.reset()
        matrix.setScale(s, s)
        matrix.postTranslate(imageLeft, imageTop)

        // 1) 图片只在方框里画，外部留给遮罩
        canvas.save()
        canvas.clipRect(cropRect)
        canvas.drawBitmap(bmp, matrix, bitmapPaint)
        canvas.restore()

        // 2) 方框外压暗，突出裁剪区
        val l = cropRect.left
        val t = cropRect.top
        val r = cropRect.right
        val b = cropRect.bottom
        canvas.drawRect(0f, 0f, width.toFloat(), t, outsidePaint)
        canvas.drawRect(0f, b, width.toFloat(), height.toFloat(), outsidePaint)
        canvas.drawRect(0f, t, l, b, outsidePaint)
        canvas.drawRect(r, t, width.toFloat(), b, outsidePaint)

        // 3) 方框内、内切圆外的四角压半透明阴影：圆里就是最终头像的样子
        val cx = cropRect.centerX()
        val cy = cropRect.centerY()
        val radius = cropRect.width() / 2f
        cornerPath.reset()
        cornerPath.addRect(cropRect, Path.Direction.CW)
        cornerPath.addCircle(cx, cy, radius, Path.Direction.CCW)
        canvas.drawPath(cornerPath, cornerPaint)

        // 4) 方框 + 内切圆 + 四角标记（对应产品稿的手绘角标）
        canvas.drawRect(cropRect, framePaint)
        canvas.drawCircle(cx, cy, radius, circlePaint)
        drawCornerMarks(canvas, l, t, r, b)
    }

    /**
     * 绘制角标记。
     *
     * @param canvas 画布
     * @param l l
     * @param t t
     * @param r r
     * @param b b
     */
    private fun drawCornerMarks(canvas: Canvas, l: Float, t: Float, r: Float, b: Float) {
        val len = 14f * density
        val gap = 6f * density
        // 左上
        canvas.drawLine(l - gap, t, l - gap - len, t, markPaint)
        canvas.drawLine(l, t - gap, l, t - gap - len, markPaint)
        // 右上
        canvas.drawLine(r + gap, t, r + gap + len, t, markPaint)
        canvas.drawLine(r, t - gap, r, t - gap - len, markPaint)
        // 左下
        canvas.drawLine(l - gap, b, l - gap - len, b, markPaint)
        canvas.drawLine(l, b + gap, l, b + gap + len, markPaint)
        // 右下
        canvas.drawLine(r + gap, b, r + gap + len, b, markPaint)
        canvas.drawLine(r, b + gap, r, b + gap + len, markPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    /**
     * 处理触摸事件实现拖拽/手势。
     *
     * @param event 触摸事件
     * @return Boolean 类型结果
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val bmp = source ?: return false
        val side = cropRect.width()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mode = Mode.DRAG
                lastX = event.getX(0)
                lastY = event.getY(0)
                parent?.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    mode = Mode.PINCH
                    pinchStartDistance = max(1f, distance(event))
                    pinchStartScale = transform.scale
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.PINCH && event.pointerCount >= 2) {
                    val maxScale = CropGeometry.coverScale(bmp.width, bmp.height, side) * 4f
                    // 系数必须相对「本次手势开始时的缩放」算，否则每个 MOVE 都把当前 scale 再乘一遍，
                    // 双指稍微一挪就会指数级放大。
                    val wanted = pinchStartScale * distance(event) / pinchStartDistance
                    transform = CropGeometry.zoomAt(
                        transform,
                        wanted / transform.scale.coerceAtLeast(0.001f),
                        (event.getX(0) + event.getX(1)) / 2f,
                        (event.getY(0) + event.getY(1)) / 2f,
                        cropRect.centerX(),
                        cropRect.centerY(),
                        bmp.width,
                        bmp.height,
                        side,
                        maxScale,
                    )
                } else if (mode == Mode.DRAG) {
                    val dx = event.getX(0) - lastX
                    val dy = event.getY(0) - lastY
                    lastX = event.getX(0)
                    lastY = event.getY(0)
                    transform = CropGeometry.clamp(
                        transform.copy(offsetX = transform.offsetX + dx, offsetY = transform.offsetY + dy),
                        bmp.width,
                        bmp.height,
                        side,
                    )
                } else {
                    return true
                }
                invalidate()
                emitCrop()
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount < 2) {
                    mode = Mode.DRAG
                    val index = if (event.actionIndex == 0) 1 else 0
                    lastX = event.getX(index)
                    lastY = event.getY(index)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mode = Mode.NONE
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    /**
     * distance相关处理。
     *
     * @param event 触摸事件
     * @return Float 类型结果
     */
    private fun distance(event: MotionEvent): Float {
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /**
     * 发出裁剪。
     */
    private fun emitCrop() {
        crop()?.let { onCropChanged?.invoke(it) }
    }
}
