package com.rabbitc.aicompanion.ui.chat

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.annotation.AttrRes
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ItemFileCardBinding
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 文件消息的卡片渲染。
 *
 * 图片继续走 [ImageMessages] 的图片网格；这里只处理文档类附件，
 * 并按扩展名给出不同图标 / 配色——`.py` 这种代码文件用 `</>`，和截图里的样式一致。
 */
object FileCards {

    /**
     * 文件类型：图标固定，颜色分两种口径。
     *
     * PDF 红 / Excel 绿是**语义色**（和正文里的危险色、成功色同源），不跟着配色变；
     * 代码与 Word 原本是「品牌蓝」，改用它所属配色的主色 —— 否则粉色主题的消息里
     * 会突兀地跳出一块蓝卡片。
     */
    enum class Kind(
        @DrawableRes val icon: Int,
        @ColorRes val tintRes: Int,
        @ColorRes val boxRes: Int,
        val label: String,
        @AttrRes val tintAttr: Int = 0,
        @AttrRes val boxAttr: Int = 0,
    ) {
        CODE(R.drawable.ic_code, 0, 0, "代码文件", R.attr.mcAccentDeep, R.attr.mcAccentSoft),
        PDF(R.drawable.ic_file, R.color.qq_danger, R.color.qq_danger_bg, "PDF"),
        DOC(R.drawable.ic_file, 0, 0, "Word 文档", R.attr.mcAccent, R.attr.mcAccentSoft),
        SHEET(R.drawable.ic_file, R.color.qq_success, R.color.qq_success_bg, "Excel 表格"),
        TEXT(R.drawable.ic_file, R.color.qq_muted, R.color.qq_field, "文本文件"),
    }

    /** 图标色：给了主题属性就按当前配色取，否则用固定语义色。 */
    private fun tintOf(context: android.content.Context, kind: Kind): Int =
        if (kind.tintAttr != 0) ThemeStyle.color(context, kind.tintAttr) else ContextCompat.getColor(context, kind.tintRes)

    /** 图标底块色，规则同 [tintOf]。 */
    private fun boxOf(context: android.content.Context, kind: Kind): Int =
        if (kind.boxAttr != 0) ThemeStyle.color(context, kind.boxAttr) else ContextCompat.getColor(context, kind.boxRes)

    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

    private val CODE_EXT = setOf(
        "py", "js", "jsx", "ts", "tsx", "kt", "kts", "java", "c", "cpp", "cc", "h", "hpp",
        "go", "rs", "php", "rb", "sh", "sql", "json", "xml", "html", "htm", "css", "yml", "yaml",
    )

    private val DOC_EXT = setOf("doc", "docx")
    private val SHEET_EXT = setOf("xls", "xlsx", "csv")

    /**
     * 是否为图片。
     *
     * @param path 路径
     * @return Boolean 类型结果
     */
    fun isImage(path: String): Boolean = ext(path) in IMAGE_EXT

    /**
     * 取文件名的小写扩展名，没有点号时返回空串。
     * @param name 文件名
     * @return 小写扩展名（不含点号）
     */
    fun ext(name: String): String =
        name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    /**
     * 按扩展名判定文件卡片类型，决定图标与配色。
     * @param name 文件名
     * @return 对应的 [Kind]，未知类型归为文本
     */
    fun kindOf(name: String): Kind = when (ext(name)) {
        in CODE_EXT -> Kind.CODE
        "pdf" -> Kind.PDF
        in DOC_EXT -> Kind.DOC
        in SHEET_EXT -> Kind.SHEET
        else -> Kind.TEXT
    }

    /**
     * 把字节数格式化为 B / KB / MB 的可读文本，按 1024 进制分档。
     * @param bytes 字节数
     * @return 带单位的容量文本
     */
    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L ->
            String.format(Locale.getDefault(), "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L ->
            String.format(Locale.getDefault(), "%.2f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    /**
     * 把数据绑定到视图或控件。
     *
     * @param container container
     * @param paths paths
     * @param isUser is用户
     * @param onOpen onOpen
     */
    fun bind(
        container: LinearLayout,
        paths: List<String>,
        isUser: Boolean,
        onOpen: (String) -> Unit,
    ) {
        container.removeAllViews()
        // 图片走 ImageMessages 网格，这里只渲染文档类附件，避免同一张图出现两份卡片
        val files = paths.filterNot(::isImage)
        container.isVisible = files.isNotEmpty()
        if (files.isEmpty()) return

        // 12dp 圆角按当前密度换算，图标底块与卡片圆角视觉对齐
        val radius = (12 * container.resources.displayMetrics.density).roundToInt().toFloat()
        files.forEach { path ->
            val file = File(path)
            val kind = kindOf(file.name)
            val binding = ItemFileCardBinding.inflate(
                LayoutInflater.from(container.context), container, false,
            )
            binding.fileName.text = file.name
            binding.fileMeta.text =
                "${formatSize(file.length())} · ${if (isUser) "已发送" else "已收到"}"
            binding.fileIcon.setImageResource(kind.icon)
            binding.fileIcon.setColorFilter(tintOf(container.context, kind))
            binding.fileIconBox.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(boxOf(container.context, kind))
            }
            binding.root.setOnClickListener { onOpen(path) }
            container.addView(binding.root)
        }
    }
}
