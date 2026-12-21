package com.rabbitc.aicompanion.ui.plugincanvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * 插件画布页的画布：用 WebView 渲染插件返回的 SVG，再把点击位置换算成 0~1 相对坐标。
 *
 * 为什么不自己用 Canvas 画棋盘：SVG 是插件按规则生成的唯一真相源（棋子坐标、选中高亮、
 * 楚河汉界都在里面），原生只负责显示 + 把点按喂回去，避免两套几何逻辑对不上。
 * 坐标口径和插件 tap_to_sq / tap_to_pos 完全一致——都是相对 SVG viewBox 的 0~1。
 *
 * 安全：只加载插件产出的 SVG，JS 关掉，不注入 @JavascriptInterface，禁文件/content 访问。
 */
class PluginCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    fun interface OnTapListener {
        /** nx/ny ∈ [0,1]，相对 SVG viewBox。 */
        fun onTap(nx: Float, ny: Float)
    }

    private val web: WebView
    private var listener: OnTapListener? = null
    /** SVG viewBox 的宽高比（h/w）。容器按此比例定高，SVG 才能铺满、点击坐标才准。 */
    private var aspect: Float = 1f

    init {
        web = WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isClickable = false
            isFocusable = false
            settings.apply {
                javaScriptEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                loadsImagesAutomatically = true
            }
            webViewClient = WebViewClient()
        }
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // WebView 会吃掉触摸；盖一层透明 View 接点击。按下/抬起位移过大算拖动，不当点击。
        val touch = android.view.View(context).apply {
            isClickable = true
            var downX = 0f
            var downY = 0f
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.x; downY = event.y; true
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        val moved = kotlin.math.hypot(event.x - downX, event.y - downY)
                        if (moved < dp(8) && width > 0 && height > 0) {
                            val nx = (event.x / width).coerceIn(0f, 1f)
                            val ny = (event.y / height).coerceIn(0f, 1f)
                            listener?.onTap(nx, ny)
                        }
                        performClick()
                        true
                    }
                    else -> false
                }
            }
        }
        addView(touch, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    @SuppressLint("SetJavaScriptEnabled")
    /**
     * 设置Svg。
     *
     * @param svg svg
     */
    fun setSvg(svg: String) {
        VIEW_BOX.find(svg)?.let { m ->
            val w = m.groupValues[3].toFloatOrNull()
            val h = m.groupValues[4].toFloatOrNull()
            if (w != null && h != null && w > 0f && h > 0f) {
                val next = h / w
                if (kotlin.math.abs(next - aspect) > 0.001f) {
                    aspect = next
                    requestLayout()
                }
            }
        }
        web.loadDataWithBaseURL(null, wrap(svg), "text/html", "utf-8", null)
    }

    /** 宽度撑满、高度按 viewBox 比例，避免 SVG 居中留白让点击坐标对不上棋子。 */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (width * aspect).toInt()
        setMeasuredDimension(width, height)
        web.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        // 透明触摸层覆盖整个棋盘
        if (childCount > 1) {
            getChildAt(1).measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
        }
    }

    /**
     * 布局子视图。
     *
     * @param changed changed
     * @param left 左边距
     * @param top 上边距
     * @param right right
     * @param bottom bottom
     */
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (i in 0 until childCount) getChildAt(i).layout(0, 0, width, height)
    }

    companion object {
        private val VIEW_BOX = Regex("""viewBox\s*=\s*["']\s*([-\d.]+)[\s,]+([-\d.]+)[\s,]+([\d.]+)[\s,]+([\d.]+)""")
    }

    /**
     * 设置OnTapListener。
     *
     * @param l l
     */
    fun setOnTapListener(l: OnTapListener) {
        listener = l
    }

    /**
     * 视图从窗口移除时停止动画或释放资源。
     */
    override fun onDetachedFromWindow() {
        runCatching { web.destroy() }
        super.onDetachedFromWindow()
    }

    /** 移除 WebView 里常见的 width=100% 缩放干扰，让 SVG 按 viewBox 铺满容器，点击坐标才准。 */
    private fun wrap(svg: String): String = """
        <!doctype html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
          html,body{margin:0;padding:0;background:transparent;overflow:hidden}
          svg{display:block;width:100%;height:100%}
        </style></head><body>$svg</body></html>
    """.trimIndent()

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param value 值
     * @return Float 类型结果
     */
    private fun dp(value: Int): Float = value * context.resources.displayMetrics.density
}
