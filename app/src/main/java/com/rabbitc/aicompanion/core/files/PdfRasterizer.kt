package com.rabbitc.aicompanion.core.files

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import kotlin.math.max

/**
 * PDF → 逐页 JPEG data-url。
 *
 * 为什么渲染成图而不是抽文本层：Android 没有内置的 PDF 文本抽取，自己写一个 CID 字体 + 编码映射
 * 的解析器收益太低（PDF 里同一段中文可能被拆成任意编码的子集字体）。渲染成图再交给视觉通道，
 * 是零依赖可达的唯一路线。
 *
 * 文档里点出的三个坑，这里逐条处理：
 * 1. `PdfRenderer` 要求 **seekable** 的 fd —— 调用方必须先把文件复制到 `filesDir`，
 *    `content://` 拿到的流不行；
 * 2. 一个 renderer 同时只能开一页，**必须 closePage**，否则大文档直接 OOM；
 * 3. 长边压在 [MAX_EDGE] 以内、JPEG 质量 [QUALITY]：1600px/80 一页约 200–400KB，
 *    十页就是 3–5MB 请求体，很多中转站直接 413。
 */
object PdfRasterizer {

    private const val TAG = "PdfRasterizer"

    /** 单次最多渲染多少页。文档口径：>15 页默认只处理前 10 页。 */
    const val MAX_PAGES = 10

    /** 长边上限（px）。 */
    private const val MAX_EDGE = 1600
    private const val QUALITY = 80

    data class Result(
        /** 每页的 `data:image/jpeg;base64,...`。 */
        val pages: List<String>,
        /** PDF 总页数。 */
        val totalPages: Int,
    ) {
        val rendered: Int get() = pages.size
        val trimmed: Boolean get() = totalPages > rendered
    }

    /**
     * 渲染前 [maxPages] 页。文件不存在 / 加密 / 损坏都返回空结果，不抛——
     * 用户发一份打不开的 PDF 时，应该得到「这份我读不了」，而不是整条消息失败。
     */
    fun rasterize(file: File, maxPages: Int = MAX_PAGES): Result {
        if (!file.exists() || file.length() == 0L) return Result(emptyList(), 0)
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val out = ArrayList<String>(maxPages)
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount
            for (i in 0 until minOf(total, maxPages)) {
                renderer.openPage(i).use { page ->
                    val scale = MAX_EDGE.toFloat() / max(page.width, page.height).toFloat()
                    val w = max(1, (page.width * scale).toInt())
                    val h = max(1, (page.height * scale).toInt())
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    // PDF 背景是透明的，不刷白底会得到一张全黑图（模型看到一片黑只会瞎猜）
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    out.add("data:image/jpeg;base64," + toJpegBase64(bitmap))
                    bitmap.recycle()
                }
            }
            Log.i(TAG, "PDF 渲染完成：${out.size}/${total} 页，${file.length() / 1024}KB")
            return Result(out, total)
        } catch (e: Exception) {
            Log.w(TAG, "PDF 渲染失败：${e.javaClass.simpleName} ${e.message}")
            return Result(emptyList(), 0)
        } finally {
            // 顺序不能反：先关 renderer 再关 fd，否则 renderer 释放时会摸到已关闭的 fd
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    private fun toJpegBase64(bitmap: Bitmap): String {
        val bos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, bos)
        return Base64.getEncoder().encodeToString(bos.toByteArray())
    }
}
