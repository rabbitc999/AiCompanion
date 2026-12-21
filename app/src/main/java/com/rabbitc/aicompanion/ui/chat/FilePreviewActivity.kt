package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.core.files.FileTextExtractor
import com.rabbitc.aicompanion.core.files.LatexInlineNormalizer
import com.rabbitc.aicompanion.core.files.PdfRasterizer
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityFilePreviewBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import io.noties.markwon.Markwon
import io.noties.markwon.ext.latex.JLatexMathPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 聊天附件预览页。
 *
 * 之前点文件只 Toast「已保存在本机」，用户既看不到内容也拿不出来。这一页按类型给预览：
 * PDF **单页全屏 + 上一页/下一页翻页**（位图一次渲染好，翻页只换 ImageView 的图）、
 * 纯文本 / docx / xlsx 抽文字；底部「另存到本机」把**原始文件**交给系统文件选择器
 * 写出去（不是抽出来的文字），保证拿到的是原封不动的那一份。
 *
 * 只认本机路径：附件在发送时就已复制进 `filesDir`（见 AGENTS.md「不持久化 content:// URI」），
 * 所以这里得到的一定是能直接 File(path) 读的本地文件。
 */
class FilePreviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFilePreviewBinding
    private val path: String by lazy { intent.getStringExtra(EXTRA_PATH).orEmpty() }
    private var fileName: String = ""
    private var fileBytes: ByteArray? = null
    /** 预览渲染出来的位图，页面销毁时统一回收，避免长文档多页驻留内存。 */
    private val pageBitmaps = mutableListOf<Bitmap>()
    /** 当前显示的 PDF 页下标（0 起）。翻页只换 ImageView 的位图，不重新渲染。 */
    private var currentPage = 0

    /**
     * Markdown 渲染器：表格 + LaTeX 块/行内公式都交给 Markwon，自己不写解析。
     * LaTeX 需要 inline-parser 插件才能识别 `$...$`；公式文字大小跟随正文 13sp。
     * 只在真正预览 md 时才 build，普通文本 / PDF 不付这个初始化成本。
     */
    private val markwon: Markwon by lazy {
        val textSize = 13f * resources.displayMetrics.scaledDensity
        Markwon.builder(this)
            .usePlugin(TablePlugin.create(this))
            .usePlugin(MarkwonInlineParserPlugin.create())
            .usePlugin(JLatexMathPlugin.create(textSize) { builder ->
                builder.inlinesEnabled(true)   // 识别 $...$，块级 $$...$$ 默认开
            })
            .build()
    }

    private var pendingSaveAs: String? = null
    private val saver: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            writePending(uri)
        }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityFilePreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveAs.setOnClickListener { saveAs() }
        binding.btnPrevPage.setOnClickListener { flipPage(-1) }
        binding.btnNextPage.setOnClickListener { flipPage(1) }
        load()
    }

    /**
     * 从数据源加载数据。
     */
    private fun load() {
        lifecycleScope.launch {
            val file = File(path)
            fileName = runCatching { file.name }.getOrDefault("文件")
            // 原文件字节读一次：既用于抽取文字，也用于另存时原样写出。
            val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull() }
            fileBytes = bytes
            binding.fileName.text = fileName
            binding.fileMeta.text = buildString {
                append(FileCards.formatSize(file.length()))
                append(" · ")
                append(FileCards.kindOf(fileName).label)
                if (bytes == null) append(" · 文件已不存在")
            }
            if (bytes == null) {
                showText("（这个文件已经不在本机了，可能已被清理。）")
                return@launch
            }
            when (FileCards.kindOf(fileName)) {
                FileCards.Kind.CODE, FileCards.Kind.TEXT, FileCards.Kind.DOC, FileCards.Kind.SHEET -> {
                    val text = extractText(bytes)
                    if (isMarkdown(text)) showMarkdown(text) else showText(text)
                }
                FileCards.Kind.PDF -> renderPdf(file)
            }
        }
    }

    /**
     * 文档类：复用聊天里同一套抽取器，但预览不截断——传 [Int.MAX_VALUE] 读全文。
     * 截断上限（6000 字）是给 prompt 注入用的，跟「用户要看完整文件」是两回事。
     * 注意 md 预览时不加 header：那行【文件:…】会在渲染后多出一个块，直接显示文件名即可。
     */
    private suspend fun extractText(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        FileTextExtractor.extract(fileName, bytes, textLimit = Int.MAX_VALUE).text
    }

    /**
     * PDF：一次渲染全部页，但只显示当前一页——单页铺满、底部翻页，比长图滚屏更适合阅读。
     * 位图留在 [pageBitmaps] 里，翻页只是换 ImageView 的内容；页面销毁时统一回收。
     */
    private suspend fun renderPdf(file: File) {
        val pages = withContext(Dispatchers.IO) {
            runCatching { PdfRasterizer.renderAllPages(file) }.getOrDefault(emptyList())
        }
        if (pages.isEmpty()) {
            showText("（这份 PDF 渲染失败，可以点下方「另存到本机」用其他应用打开。）")
            return
        }
        pageBitmaps.addAll(pages)
        currentPage = 0
        // PDF 与文档区互斥：隐藏可滚动的 scrollBox，占满屏幕的是全屏 pdfBox
        binding.scrollBox.isVisible = false
        binding.pdfBox.isVisible = true
        showPdfPage()
        // 缩放提示只在首次进入展示几秒，之后淡出，别一直挡着页面
        binding.pdfHint.isVisible = true
        binding.pdfHint.postDelayed({ binding.pdfHint.isVisible = false }, 3500L)
    }

    /** 把 [currentPage] 那张位图铺到舞台上，并更新页码与翻页按钮的可用状态。 */
    private fun showPdfPage() {
        val total = pageBitmaps.size
        if (total == 0) return
        if (currentPage !in 0 until total) currentPage = 0
        binding.pdfPage.setImageBitmap(pageBitmaps[currentPage])
        binding.pdfPage.contentDescription = "第 ${currentPage + 1} 页，共 $total 页"
        binding.pdfPageLabel.text = "第 ${currentPage + 1} / $total 页"
        binding.btnPrevPage.isEnabled = currentPage > 0
        binding.btnNextPage.isEnabled = currentPage < total - 1
        // 禁用态让箭头淡一点，端点处不误导
        binding.btnPrevPage.alpha = if (currentPage > 0) 1f else 0.35f
        binding.btnNextPage.alpha = if (currentPage < total - 1) 1f else 0.35f
    }

    /** 翻页：delta 为 -1 上一页 / +1 下一页，边界处什么也不做。 */
    private fun flipPage(delta: Int) {
        val next = currentPage + delta
        if (next !in pageBitmaps.indices) return
        currentPage = next
        showPdfPage()
    }

    /**
     * md：交给 Markwon 渲染成带样式的富文本（标题/列表/表格/代码/LaTeX 公式）。
     * 先做行内公式归一化——Markwon 只认 `$$...$$`，通用文档的 `$...$` 要先补成双美元。
     */
    private fun showMarkdown(raw: String) {
        binding.scrollBox.isVisible = true
        binding.pdfBox.isVisible = false
        binding.textBox.isVisible = true
        val normalized = LatexInlineNormalizer.normalize(raw)
        runCatching { markwon.setMarkdown(binding.textContent, normalized) }
            .onFailure { binding.textContent.text = raw }   // 渲染异常时至少显示原文，不白屏
    }

    /**
     * 要不要按 markdown 渲染：看后缀，也看内容特征。
     * 从聊天记录复制出来、或存成 .txt 的 md 正文同样能按格式显示——只要出现标题/围栏/表格/公式/粗体。
     */
    private fun isMarkdown(raw: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext == "md" || ext == "markdown") return true
        if (LatexInlineNormalizer.hasFormula(raw)) return true
        return raw.lineSequence().any {
            val t = it.trim()
            t.matches(Regex("^#{1,6}\\s+.+")) || t.startsWith("```") ||
                t.contains("**") || (t.startsWith("|") && t.endsWith("|"))
        }
    }

    /**
     * 显示文本。
     *
     * @param text 文本内容
     */
    private fun showText(text: String) {
        binding.scrollBox.isVisible = true
        binding.pdfBox.isVisible = false
        binding.textBox.isVisible = true
        binding.textContent.movementMethod = null
        binding.textContent.text = text
    }

    /**
     * 页面或视图销毁时释放资源、解绑监听。
     * 防止监听器持有引用造成泄漏。
     */
    override fun onDestroy() {
        pageBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        pageBitmaps.clear()
        super.onDestroy()
    }

    /**
     * 保存As。
     */
    private fun saveAs() {
        val bytes = fileBytes
        if (bytes == null) {
            Toast.makeText(this, "文件读取失败，无法另存", Toast.LENGTH_SHORT).show()
            return
        }
        pendingSaveAs = fileName
        saver.launch(fileName)
    }

    /**
     * 写入Pending。
     *
     * @param uri 资源 URI
     */
    private fun writePending(uri: Uri?) {
        val name = pendingSaveAs
        pendingSaveAs = null
        val bytes = fileBytes
        if (uri == null || name == null || bytes == null) return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }.getOrNull() != null
            }
            Toast.makeText(
                this@FilePreviewActivity,
                if (ok) "已另存：$name" else "写入失败，换个位置再试一次",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    companion object {
        private const val EXTRA_PATH = "path"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param path 路径
         * @return Intent 类型结果
         */
        fun intent(context: Context, path: String): Intent =
            Intent(context, FilePreviewActivity::class.java).putExtra(EXTRA_PATH, path)
    }
}
