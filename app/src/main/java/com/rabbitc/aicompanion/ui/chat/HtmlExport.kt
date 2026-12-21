package com.rabbitc.aicompanion.ui.chat

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * 把 AI 画的 SVG / HTML 导出成 PNG 存进相册。
 *
 * 做法是「离屏 WebView 渲染」：按 1440px 宽排版后把内容画到 Canvas 上，
 * 再按内容的实际包围盒裁掉四周空白。这样导出的图和屏幕上看到的一致，
 * 不用自己写 SVG 解析器，也不会出现「一张大白纸里缩着一个小卡片」。
 *
 * 三个坑（都踩过）：
 * 1. 没 attach 到窗口的 WebView 不绘制，画出来全白 —— 必须挂进弹窗的 root，
 *    再用 translationX 挪到屏幕外；
 * 2. 未 attach 的 View 调 post{} 只是压进「等 attach 再跑」的队列，永远不执行 ——
 *    延迟统一用 Handler(mainLooper)；
 * 3. 固定宽度的卡片按原尺寸导出会小得可怜 —— 先按画布宽度 zoom 放大再量尺寸。
 */
object HtmlExport {

    private const val EXPORT_WIDTH = 1440
    private const val MAX_HEIGHT = 4096
    private const val MAX_EXPORT_SIDE = 2400
    private const val ALBUM = "陪伴Ta"

    /** 在相册里单独建一个目录，方便用户找。 */
    fun fileName(): String = "companion_${System.currentTimeMillis()}.png"

    private val main = Handler(Looper.getMainLooper())

    /**
     * 渲染并保存。必须在主线程调用（WebView 只能在主线程创建与绘制）。
     *
     * @param host   任意已 attach 的容器（这里传全屏预览的根 ViewGroup），用来挂载离屏 WebView
     * @param onDone 保存结果，成功时带上相册里的落点描述
     */
    fun saveAsPng(host: ViewGroup, block: RichContent.Block, onDone: (Boolean, String) -> Unit) {
        val context = host.context
        val web = WebView(context)
        web.settings.javaScriptEnabled = true // 只用来读一次内容尺寸
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.setBackgroundColor(Color.WHITE)
        web.layoutParams = FrameLayout.LayoutParams(EXPORT_WIDTH, MAX_HEIGHT)
        // 挪到屏幕外：既要 attach 才能画，又不想让用户看到一张大白页闪一下
        web.translationX = -20000f

        var finished = false
        /**
         * finish相关处理。
         *
         * @param ok ok
         * @param message 消息
         */
        fun finish(ok: Boolean, message: String) {
            if (finished) return
            finished = true
            runCatching { host.removeView(web) }
            runCatching { web.destroy() }
            onDone(ok, message)
        }

        web.webViewClient = object : WebViewClient() {
            /**
             * on页Finished相关处理。
             *
             * @param view 目标视图
             * @param url 链接
             */
            override fun onPageFinished(view: WebView, url: String?) {
                // 等一帧排版稳定（zoom 放大发生在脚本里，渐变与字体度量也要重算）
                main.postDelayed({ measureAndSave(context, view, block) { ok, msg -> finish(ok, msg) } }, 260)
            }

            /**
             * onReceived错误相关处理。
             *
             * @param view 目标视图
             * @param errorCode 错误Code
             * @param description description
             * @param failingUrl failingUrl
             */
            override fun onReceivedError(
                view: WebView,
                errorCode: Int,
                description: String,
                failingUrl: String?,
            ) {
                finish(false, "保存失败：渲染出错")
            }
        }

        host.addView(web)
        // 兜底：万一 onPageFinished 不回调，8 秒后解锁按钮，别让界面卡在「正在保存…」
        main.postDelayed({
            if (!finished) finish(false, "保存失败：渲染超时")
        }, 8000)
        web.loadDataWithBaseURL(null, HtmlPreview.buildHtmlForExport(block), "text/html", "utf-8", null)
    }

    /** 先量内容包围盒，再按包围盒裁一张干净的图。量不到就退回「整页 4:3」。 */
    private fun measureAndSave(
        context: Context,
        web: WebView,
        block: RichContent.Block,
        onDone: (Boolean, String) -> Unit,
    ) {
        layout(web, EXPORT_WIDTH, MAX_HEIGHT)
        web.evaluateJavascript(HtmlPreview.MEASURE_RECT_JS) { raw ->
            val rect = parseRect(raw)
            val density = context.resources.displayMetrics.density
            val pad = (12 * density).roundToInt()
            if (rect == null) {
                // 整篇 <html> 文档里没有 .cp-wrap：按原来 4:3 画布整张输出
                draw(context, web, EXPORT_WIDTH, exportHeight(block), 0f, 0f, 0, onDone)
                return@evaluateJavascript
            }
            // rect 是 CSS 像素，画布是设备像素：乘上 density 才对得上
            val left = rect[0] * density
            val top = rect[1] * density
            val width = (rect[2] * density + pad * 2).roundToInt().coerceIn(200, MAX_EXPORT_SIDE)
            val height = (rect[3] * density + pad * 2).roundToInt().coerceIn(200, MAX_HEIGHT)
            draw(context, web, width, height, left, top, pad, onDone)
        }
    }

    /**
     * layout相关处理。
     *
     * @param web web
     * @param width width
     * @param height height
     */
    private fun layout(web: WebView, width: Int, height: Int) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        web.measure(widthSpec, heightSpec)
        web.layout(0, 0, width, height)
        web.scrollTo(0, 0)
    }

    /** 包围盒是 CSS 像素、可能带小数，按它裁：画布先平移到内容左上角，再整体绘制。 */
    private fun draw(
        context: Context,
        web: WebView,
        width: Int,
        height: Int,
        offsetX: Float,
        offsetY: Float,
        pad: Int,
        onDone: (Boolean, String) -> Unit,
    ) {
        runCatching {
            layout(web, EXPORT_WIDTH, MAX_HEIGHT)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            canvas.translate(pad - offsetX, pad - offsetY)
            web.draw(canvas)

            val saved = writeToGallery(context, bitmap)
            bitmap.recycle()
            if (saved) {
                onDone(true, "已保存到相册 › $ALBUM")
            } else {
                onDone(false, "保存失败：无法写入相册")
            }
        }.onFailure {
            onDone(false, "保存失败：${it.javaClass.simpleName}")
        }
    }

    /** evaluateJavascript 回来的是 JSON 化过的字符串：形如 "\"12,3,400,200\""。 */
    private fun parseRect(raw: String?): FloatArray? {
        val text = raw?.trim()?.trim('"') ?: return null
        if (text.isEmpty() || text == "null") return null
        val parts = text.split(',').mapNotNull { it.trim().toFloatOrNull() }
        if (parts.size < 4) return null
        val w = parts[2]
        val h = parts[3]
        if (w < 2f || h < 2f) return null
        return floatArrayOf(parts[0], parts[1], w, h)
    }

    /** 页面上量不到尺寸时的兜底：SVG 用 viewBox 定比例，其余按 4:3。 */
    private fun exportHeight(block: RichContent.Block, width: Int = EXPORT_WIDTH): Int {
        HtmlPreview.svgRatio(block.code)?.let { ratio ->
            return (width * ratio).roundToInt().coerceIn(200, MAX_HEIGHT)
        }
        return width * 3 / 4
    }

    /**
     * 把模型写的那段源码原样存成 .svg / .html。
     *
     * 存 Downloads 而不是相册：源文件是给人拿去改的，用户能在文件管理器里直接找到、
     * 也能拖进浏览器打开。
     */
    fun saveSource(context: Context, block: RichContent.Block, onDone: (Boolean, String) -> Unit) {
        val isSvg = block.lang == "svg" || block.lang == "xml" ||
            block.code.trimStart().startsWith("<svg", true)
        val ext = if (isSvg) "svg" else "html"
        val mime = if (isSvg) "image/svg+xml" else "text/html"
        val name = "companion_${System.currentTimeMillis()}.$ext"
        val bytes = block.code.toByteArray(Charsets.UTF_8)
        val ok = runCatching { writeFile(context, name, mime, bytes) }.getOrDefault(false)
        onDone(
            ok,
            if (ok) "已保存到 下载 › 陪伴Ta › $name" else "保存失败：无法写入下载目录",
        )
    }

    /**
     * 写入文件。
     *
     * @param context 上下文
     * @param name name
     * @param mime mime
     * @param bytes 字节数
     * @return Boolean 类型结果
     */
    private fun writeFile(context: Context, name: String, mime: String, bytes: ByteArray): Boolean {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + File.separator + ALBUM,
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return true
        }
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            ALBUM,
        )
        if (!dir.exists() && !dir.mkdirs()) return false
        File(dir, name).writeBytes(bytes)
        return true
    }

    /**
     * 写入ToGallery。
     *
     * @param context 上下文
     * @param bitmap bitmap
     * @return Boolean 类型结果
     */
    private fun writeToGallery(context: Context, bitmap: Bitmap): Boolean {
        val name = fileName()
        val resolver = context.contentResolver
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + File.separator + ALBUM,
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri: Uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                // Android 9 及以下没有 RELATIVE_PATH，直接写公共 Pictures 目录
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    ALBUM,
                )
                if (!dir.exists() && !dir.mkdirs()) return false
                val file = File(dir, name)
                FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                // 让相册马上能扫到
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("image/png"),
                    null,
                )
                true
            }
        }.getOrDefault(false)
    }
}
