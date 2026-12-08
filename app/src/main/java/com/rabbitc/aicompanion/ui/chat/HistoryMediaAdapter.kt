package com.rabbitc.aicompanion.ui.chat

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.databinding.ItemHistoryAiImageBinding
import com.rabbitc.aicompanion.databinding.ItemHistoryDayBinding
import com.rabbitc.aicompanion.databinding.ItemHistoryFileBinding
import com.rabbitc.aicompanion.databinding.ItemHistoryImageBinding

/** 图片 / 文件分类查找的列表项：日期分隔行 + 图片格子 + AI 画图卡片 + 文件行。 */
sealed interface HistoryItem {
    data class Day(val label: String) : HistoryItem
    data class Image(val path: String) : HistoryItem

    /** AI 写的 SVG / HTML，用聊天页同一套 [HtmlPreview] 渲染与预览。 */
    data class AiImage(val block: RichContent.Block, val messageId: Long, val meta: String) : HistoryItem

    data class File(val path: String, val meta: String) : HistoryItem
}

/**
 * 分类查找适配器。
 *
 * 图片用 3 列网格（日期行、AI 画图卡片和文件行占满整行，span 由页面的 SpanSizeLookup 决定），
 * 文件用单列行；点图片全屏预览，点 AI 画图走 [HtmlPreview.showFullScreen]，点文件进
 * [FilePreviewActivity] 看内容 / 另存。
 */
class HistoryMediaAdapter(
    private val onOpenImage: (String) -> Unit,
    private val onOpenFile: (String) -> Unit,
    private val onOpenBlock: (RichContent.Block) -> Unit,
) : ListAdapter<HistoryItem, RecyclerView.ViewHolder>(DIFF) {

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is HistoryItem.Day -> TYPE_DAY
        is HistoryItem.Image -> TYPE_IMAGE
        is HistoryItem.AiImage -> TYPE_AI_IMAGE
        is HistoryItem.File -> TYPE_FILE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_DAY -> DayVH(ItemHistoryDayBinding.inflate(inflater, parent, false))
            TYPE_IMAGE -> ImageVH(ItemHistoryImageBinding.inflate(inflater, parent, false))
            TYPE_AI_IMAGE -> AiImageVH(ItemHistoryAiImageBinding.inflate(inflater, parent, false))
            else -> FileVH(ItemHistoryFileBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is DayVH -> holder.b.dayLabel.text = (getItem(position) as HistoryItem.Day).label
            is ImageVH -> holder.bind((getItem(position) as HistoryItem.Image).path)
            is AiImageVH -> holder.bind(getItem(position) as HistoryItem.AiImage)
            is FileVH -> holder.bind(getItem(position) as HistoryItem.File)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is AiImageVH) holder.release()
        super.onViewRecycled(holder)
    }

    /** `getItem` 是 protected，页面的 SpanSizeLookup 需要用这个公开入口判断当前格的跨度。 */
    fun itemAt(position: Int): HistoryItem = getItem(position)

    private class DayVH(val b: ItemHistoryDayBinding) : RecyclerView.ViewHolder(b.root)

    private inner class ImageVH(private val b: ItemHistoryImageBinding) :
        RecyclerView.ViewHolder(b.root) {
        fun bind(path: String) {
            val bitmap = ImageMessages.load(path, 360)
            if (bitmap == null) {
                b.image.setImageDrawable(null)
                b.image.setBackgroundColor(0xFFF1F2F4.toInt())
            } else {
                b.image.setBackgroundResource(0)
                b.image.setImageBitmap(bitmap)
            }
            b.root.setOnClickListener { onOpenImage(path) }
        }
    }

    /** AI 画图卡片：渲染交给 [HtmlPreview]，和聊天页完全同一套；点开也是同一个全屏预览器。 */
    private inner class AiImageVH(private val b: ItemHistoryAiImageBinding) :
        RecyclerView.ViewHolder(b.root) {
        fun bind(item: HistoryItem.AiImage) {
            b.meta.text = item.meta
            val width = b.root.resources.displayMetrics.widthPixels -
                ImageMessages.dp(b.root.context, 48)
            HtmlPreview.bind(b.blockContainer, listOf(item.block), width, onOpenBlock)
        }

        fun release() {
            HtmlPreview.destroyChildren(b.blockContainer)
        }
    }

    private inner class FileVH(private val b: ItemHistoryFileBinding) :        RecyclerView.ViewHolder(b.root) {
        fun bind(item: HistoryItem.File) {
            b.name.text = item.path.substringAfterLast('/').substringAfterLast('\\')
            b.meta.text = item.meta
            b.root.setOnClickListener { onOpenFile(item.path) }
            b.root.visibility = View.VISIBLE
        }
    }

    companion object {
        private const val TYPE_DAY = 0
        private const val TYPE_IMAGE = 1
        private const val TYPE_AI_IMAGE = 2
        private const val TYPE_FILE = 3

        private val DIFF = object : DiffUtil.ItemCallback<HistoryItem>() {
            override fun areItemsTheSame(oldItem: HistoryItem, newItem: HistoryItem): Boolean =
                when {
                    oldItem is HistoryItem.Day && newItem is HistoryItem.Day -> oldItem.label == newItem.label
                    oldItem is HistoryItem.Image && newItem is HistoryItem.Image -> oldItem.path == newItem.path
                    oldItem is HistoryItem.AiImage && newItem is HistoryItem.AiImage ->
                        oldItem.messageId == newItem.messageId && oldItem.block.code == newItem.block.code
                    oldItem is HistoryItem.File && newItem is HistoryItem.File -> oldItem.path == newItem.path
                    else -> false
                }

            override fun areContentsTheSame(oldItem: HistoryItem, newItem: HistoryItem): Boolean =
                oldItem == newItem
        }
    }
}
