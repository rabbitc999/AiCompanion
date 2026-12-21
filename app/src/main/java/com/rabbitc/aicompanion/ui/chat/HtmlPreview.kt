package com.rabbitc.aicompanion.ui.chat

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.rabbitc.aicompanion.R
import kotlin.math.roundToInt

/**
 * 把 AI 输出的 ```svg / ```html 渲染成图。
 *
 * 为什么用 WebView：SVG 和 HTML 都是浏览器原生的渲染目标，WebView 一行 loadData 就能画出来，
 * 不用引第三方 SVG 库；而且模型写的 CSS 动效、渐变、滤镜都能原样生效。
 *
 * 安全边界（模型输出等于不可信输入）：
 * - JS 开着（模型可以用 CSS/JS 做动图），但**不注入任何 @JavascriptInterface**，
 *   脚本拿不到原生能力；导出 PNG 时会把 <script> 剥掉，保证导出图是确定的；
 * - 禁止文件与 content 访问，不能读到应用私有目录；
 * - 不加载外部资源也没关系（断网也能看），但外链图片会因为没网而空着，prompt 里已要求自包含。
 */
object HtmlPreview {

    private const val MAX_SVG_HEIGHT_DP = 300
    private const val MIN_SVG_HEIGHT_DP = 120
    private const val HTML_HEIGHT_DP = 160
    private const val MAX_HTML_HEIGHT_DP = 320

    /** 把若干代码块铺进 [container]，返回是否真的渲染了东西。 */
    @SuppressLint("SetJavaScriptEnabled")
    fun bind(
        container: LinearLayout,
        blocks: List<RichContent.Block>,
        maxWidthPx: Int,
        onOpen: (RichContent.Block) -> Unit,
    ): Boolean {
        destroyChildren(container)
        if (blocks.isEmpty()) {
            container.isVisible = false
            return false
        }
        container.isVisible = true

        val context = container.context
        val gap = ImageMessages.dp(context, 6)
        blocks.forEachIndexed { index, block ->
            val wrapper = FrameLayout(context).apply {
                // 和聊天里的照片走同一条描边：圆角保留，外加 1dp 灰边。
                // SVG / HTML 都铺同一层浅灰底，卡片内容区一眼能看出来。
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = ImageMessages.dp(context, 10).toFloat()
                    setStroke(
                        ImageMessages.dp(context, 1),
                        ContextCompat.getColor(context, R.color.qq_image_border),
                    )
                    setColor(ContextCompat.getColor(context, R.color.qq_field))
                }
                val pad = ImageMessages.dp(context, 6)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(maxWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = if (index == 0) 0 else gap
                }
            }
            val height = heightFor(block, maxWidthPx, context)
            val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
            val web = createWebView(context).apply { layoutParams = params }
            if (!block.code.contains("<svg", true)) {
                // HTML 的高度事先不知道：加载完用 scrollHeight 量一次再收紧/撑开。
                // WebView.contentHeight 不可靠（它给的是视口高度，卡片会被截断），
                // 所以这里开 JS 只为了读一次高度，页面里的 <script> 在拼接前已经被剥掉了。
                val density = context.resources.displayMetrics.density
                val minPx = ImageMessages.dp(context, 80)
                val maxPx = ImageMessages.dp(context, MAX_HTML_HEIGHT_DP)
                web.webViewClient = object : WebViewClient() {
                    /**
                     * on页Finished相关处理。
                     *
                     * @param view 目标视图
                     * @param url 链接
                     */
                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript(MEASURE_JS) { value ->
                            val css = value?.trim()?.toFloatOrNull() ?: return@evaluateJavascript
                            if (css <= 0f) return@evaluateJavascript
                            val target = (css * density).toInt().coerceIn(minPx, maxPx)
                            if (target != params.height) {
                                params.height = target
                                view.requestLayout()
                            }
                        }
                    }
                }
            }
            web.loadDataWithBaseURL(null, buildHtml(block), "text/html", "utf-8", null)
            wrapper.addView(web)
            // WebView 会吃掉触摸事件，父容器的 click 永远收不到；而直接在 ACTION_DOWN 里转发
            // 又会让「滑动列表」变成「点开大图」。所以盖一层透明 View 专门接点击：
            // 手指抬起且没怎么移动才算点击，真正的滑动仍然交给外面的列表处理。
            val tap = View(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                isClickable = true
                setOnClickListener { onOpen(block) }
            }
            wrapper.addView(tap)
            container.addView(wrapper)
        }
        return true
    }

    /** 离开屏幕或被回收时要主动销毁：WebView 持有 Context，不销毁会漏内存。 */
    fun destroyChildren(container: LinearLayout) {
        for (i in 0 until container.childCount) {
            val wrapper = container.getChildAt(i) as? FrameLayout ?: continue
            for (j in 0 until wrapper.childCount) {
                (wrapper.getChildAt(j) as? WebView)?.let {
                    it.stopLoading()
                    it.destroy()
                }
            }
        }
        container.removeAllViews()
    }

    @SuppressLint("SetJavaScriptEnabled")
    /**
     * 创建WebView。
     *
     * @param context 上下文
     * @return WebView 类型结果
     */
    private fun createWebView(context: Context): WebView =
        WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isClickable = false
            isFocusable = false
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                loadsImagesAutomatically = true
                useWideViewPort = true
                loadWithOverviewMode = true
                textZoom = 100
            }
            webViewClient = WebViewClient()
        }

    /** SVG 用 viewBox 反推宽高比，避免固定高度把图拉变形；HTML 给个固定高度，点开看全屏。 */
    private fun heightFor(block: RichContent.Block, widthPx: Int, context: Context): Int {
        val minHeight = ImageMessages.dp(context, MIN_SVG_HEIGHT_DP)
        val maxHeight = ImageMessages.dp(context, MAX_SVG_HEIGHT_DP)
        if (!block.code.contains("<svg", true)) return ImageMessages.dp(context, HTML_HEIGHT_DP)

        val box = VIEW_BOX.find(block.code)
        if (box != null) {
            val w = box.groupValues[3].toFloatOrNull() ?: 0f
            val h = box.groupValues[4].toFloatOrNull() ?: 0f
            if (w > 0f && h > 0f) {
                return (widthPx * h / w).roundToInt().coerceIn(minHeight, maxHeight)
            }
        }
        return minHeight + (maxHeight - minHeight) / 2
    }

    private val VIEW_BOX = Regex("""viewBox\s*=\s*["']\s*([-\d.]+)[\s,]+([-\d.]+)[\s,]+([-\d.]+)[\s,]+([-\d.]+)""")

    /** 模型有时给片段、有时给整篇 HTML，两种情况都要能跑。 */
    /** 读一次页面真实高度（CSS 像素）。 */
    private const val MEASURE_JS =
        "(function(){var d=document.documentElement;var b=document.body;" +
            "return Math.max(d?d.scrollHeight:0,b?b.scrollHeight:0,d?d.offsetHeight:0);})()"

    /** 模型输出等于不可信输入：<script> 一律剥掉，JS 只留给上面那句量高度的代码用。 */
    private fun stripped(code: String): String =
        code.replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")

    /**
     * 导出专用：白底、按画布宽度放大到接近满宽，交给 HtmlExport 量完尺寸再裁掉四周空白。
     * 和全屏预览同一套版式，导出的图跟屏幕上看到的一样，不会缩在角落。
     */
    fun buildHtmlForExport(block: RichContent.Block): String {
        val code = stripped(block.code)
        val isFullPage = code.contains("<html", true) || code.contains("<!doctype", true)
        if (isFullPage) {
            return if (code.contains("name=\"viewport\"", true)) code else injectViewport(code)
        }
        return """
            <!doctype html>
            <html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html, body { margin: 0; padding: 0; background: #FFFFFF; }
              body {
                margin: 0; padding: 0;
                font-family: -apple-system, "PingFang SC", sans-serif;
              }
              /* 靠左上角排版（不居中）：zoom 之后元素原点仍在 (0,0)，
                 裁图时位移量才不会算错。 */
              .cp-wrap { display: inline-block; }
              ${svgRule(code)}
            </style>
            </head><body><div class="cp-wrap">$code</div>
            <script>$EXPORT_FIT_JS</script></body></html>
        """.trimIndent()
    }

    /**
     * 读 .cp-wrap 放大后的包围盒（CSS 像素），导出时用它裁掉四周空白。
     *
     * 注意：WebView 里 getBoundingClientRect() 给的是 zoom 之前的排版尺寸，
     * 而实际绘制已经被 zoom 放大了，所以要自己乘上 zoom 系数，否则只会截到左上角一块。
     */
    const val MEASURE_RECT_JS =
        "(function(){var w=document.querySelector('.cp-wrap');if(!w)return '';" +
            "var z=parseFloat(w.style.zoom)||1;var r=w.getBoundingClientRect();" +
            "return [r.left*z,r.top*z,r.width*z,r.height*z].join(',');})()"

    /** 导出时按画布宽度把内容放大到 92%（卡片常常只有 200px 宽，不放大导出就是一小块）。 */
    private const val EXPORT_FIT_JS =
        "(function(){function fit(){var w=document.querySelector('.cp-wrap');if(!w)return;" +
            "var rw=(w.getBoundingClientRect().width||0);if(rw<2)return;" +
            "var s=window.innerWidth*0.92/rw;if(Math.abs(s-1)>0.02)w.style.zoom=s;}" +
            "setTimeout(fit,30);setTimeout(fit,200);})()"

    /**
     * SVG 有 viewBox 就按 viewBox 定像素尺寸，再由外层等比缩放。
     * 不写死的话 svg 默认 width:100% 会和「按内容撑开」的父容器互相依赖，量出来的尺寸不稳定。
     */
    private fun svgRule(code: String): String {
        val box = VIEW_BOX.find(code) ?: return ".cp-wrap svg { display: block; max-width: 100vw; max-height: 100vh; }"
        val w = box.groupValues[3].toFloatOrNull() ?: 0f
        val h = box.groupValues[4].toFloatOrNull() ?: 0f
        return if (w > 0f && h > 0f) {
            ".cp-wrap svg { display: block; width: ${w}px; height: ${h}px; }"
        } else {
            ".cp-wrap svg { display: block; max-width: 100vw; max-height: 100vh; }"
        }
    }

    /** SVG 的高宽比（h / w）；不是 SVG 或取不到 viewBox 时返回 null。 */
    fun svgRatio(code: String): Float? {
        val box = VIEW_BOX.find(code) ?: return null
        val w = box.groupValues[3].toFloatOrNull() ?: return null
        val h = box.groupValues[4].toFloatOrNull() ?: return null
        if (w <= 0f || h <= 0f) return null
        return h / w
    }

    /**
     * 构建Html。
     *
     * @param block block
     * @param fullScreen fullScreen
     * @return String 类型结果
     */
    private fun buildHtml(block: RichContent.Block, fullScreen: Boolean = false): String {
        // 预览保留模型写的 <script>（CSS/JS 动图要它），否则动图不会动
        val code = block.code
        val pageBg = if (fullScreen) "#000000" else "transparent"
        val isFullPage = code.contains("<html", true) || code.contains("<!doctype", true)
        if (isFullPage) {
            return if (code.contains("name=\"viewport\"", true)) code else injectViewport(code)
        }
        // 全屏看的是单张图/单张卡片：一律放到屏幕正中间。
        // 模型给的常是固定 px 宽的卡片（比如 width:200px），不放大就只是屏幕角落的一小块，
        // 所以量完尺寸后按比例撑到接近满屏（放大不超 2.6 倍，太高/太宽的只许缩小）。
        if (fullScreen) {
            val rule = svgRule(block.code)
            return """
                <!doctype html>
                <html><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                  html, body { margin: 0; padding: 0; height: 100%; background: #000000; overflow: hidden; }
                  body {
                    display: flex; align-items: center; justify-content: center;
                    font-family: -apple-system, "PingFang SC", sans-serif;
                  }
                  .cp-wrap { flex: none; }
                  $rule
                </style>
                </head><body><div class="cp-wrap">$code</div>
                <script>$FIT_JS</script></body></html>
            """.trimIndent()
        }
        return """
            <!doctype html>
            <html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html, body { margin: 0; padding: 0; background: $pageBg; }
              body { font-family: -apple-system, "PingFang SC", sans-serif; }
              svg { display: block; width: 100%; height: auto; }
            </style>
            </head><body>$code</body></html>
        """.trimIndent()
    }

    /**
     * 全屏时把内容撑到屏幕大小。
     *
     * 用 zoom 而不是 transform: scale —— transform 是拿原尺寸的位图去放大，字会糊；
     * zoom 会按新尺寸重新排版，字还是清晰的。
     * 只量一次（done 标记）：放大后再量会把放大后的尺寸当成原始尺寸，越量越小。
     */
    private const val FIT_JS =
        "(function(){var done=false;function fit(){if(done)return;var w=document.querySelector('.cp-wrap');" +
            "if(!w)return;var vw=window.innerWidth,vh=window.innerHeight;" +
            "var r=w.getBoundingClientRect(),rw=r.width||1,rh=r.height||1;if(rw<2)return;done=true;" +
            "var s=rh>=vh?Math.min(1,vw/rw*0.92):Math.min(vw*0.92/rw,vh*0.92/rh,2.6);" +
            "if(s>0.2&&Math.abs(s-1)>0.02){w.style.zoom=s;}}" +
            "setTimeout(fit,50);setTimeout(fit,300);window.addEventListener('resize',function(){done=false;fit();});})()"

    /**
     * injectViewport相关处理。
     *
     * @param html html
     * @return String 类型结果
     */
    private fun injectViewport(html: String): String {
        val meta = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
        return when {
            html.contains("<head>", true) -> html.replaceFirst(Regex("<head>", RegexOption.IGNORE_CASE), "<head>$meta")
            else -> meta + html
        }
    }

    /** 全屏看这张图：黑底铺满、支持双指缩放，右下角可以把当前这张存成 PNG。 */
    @SuppressLint("SetJavaScriptEnabled")
    fun showFullScreen(context: Context, block: RichContent.Block) {
        // 不能用 Theme_Black_NoTitleBar_Fullscreen：那个主题带 FLAG_FULLSCREEN，
        // 系统会把状态栏整个藏掉，root 再怎么留 padding 也只是空出一截黑边。
        // 换成非 Fullscreen 的暗色主题，状态栏由系统正常画出，再自己铺黑底 + 白图标。
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar)
        dialog.window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
        val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        // 全屏预览自己吃系统栏：顶部留出状态栏，底部留出手势条，内容不再被盖住。
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val web = createWebView(context).apply {
            setBackgroundColor(Color.BLACK)
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = true
            isClickable = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.setSupportZoom(true)
            settings.useWideViewPort = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            loadDataWithBaseURL(null, buildHtml(block, fullScreen = true), "text/html", "utf-8", null)
        }
        root.addView(web)
        val save = TextView(context).apply {
            text = "保存图片"
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundResource(com.rabbitc.aicompanion.R.drawable.bg_overlay_pill)
            val padH = ImageMessages.dp(context, 18)
            val padV = ImageMessages.dp(context, 10)
            setPadding(padH, padV, padH, padV)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                bottomMargin = ImageMessages.dp(context, 40)
                marginEnd = ImageMessages.dp(context, 16)
            }
            setOnClickListener {
                isEnabled = false
                text = "正在保存…"
                HtmlExport.saveAsPng(root, block) { ok, message ->
                    text = if (ok) "保存图片" else "重试"
                    isEnabled = true
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(save)

        val saveSource = TextView(context).apply {
            text = "保存源文件"
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundResource(com.rabbitc.aicompanion.R.drawable.bg_overlay_pill)
            val padH = ImageMessages.dp(context, 18)
            val padV = ImageMessages.dp(context, 10)
            setPadding(padH, padV, padH, padV)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.START
                bottomMargin = ImageMessages.dp(context, 40)
                marginStart = ImageMessages.dp(context, 16)
            }
            setOnClickListener {
                HtmlExport.saveSource(context, block) { ok, message ->
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(saveSource)
        dialog.setContentView(
            root,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        ViewCompat.requestApplyInsets(root)
        dialog.window?.let { window: Window ->
            window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            window.setGravity(Gravity.CENTER)
        }
        dialog.setOnDismissListener { web.destroy() }
        dialog.show()
        // show() 之后 decorView 才挂到窗口上，这时设置图标颜色才生效：
        // 预览是黑底，状态栏图标必须是白色，否则时间/电量看不见。
        dialog.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView)?.isAppearanceLightStatusBars = false
        }
    }
}
