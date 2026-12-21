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
    /**
     * Day 类。
     */
    data class Day(val label: String) : HistoryItem
    /**
     * Image 类。
     */
    data class Image(val path: String) : HistoryItem

    /** AI 写的 SVG / HTML，用聊天页同一套 [HtmlPreview] 渲染与预览。 */
    data class AiImage(val block: RichContent.Block, val messageId: Long, val meta: String) : HistoryItem

    /**
     * File 类。
     */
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

    /**
     * 返回指定位置的类型以区分条目布局。
     *
     * @param position 列表位置
     * @return Int 类型结果
     */
    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is HistoryItem.Day -> TYPE_DAY
        is HistoryItem.Image -> TYPE_IMAGE
        is HistoryItem.AiImage -> TYPE_AI_IMAGE
        is HistoryItem.File -> TYPE_FILE
    }

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return RecyclerView.ViewHolder 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_DAY -> DayVH(ItemHistoryDayBinding.inflate(inflater, parent, false))
            TYPE_IMAGE -> ImageVH(ItemHistoryImageBinding.inflate(inflater, parent, false))
            TYPE_AI_IMAGE -> AiImageVH(ItemHistoryAiImageBinding.inflate(inflater, parent, false))
            else -> FileVH(ItemHistoryFileBinding.inflate(inflater, parent, false))
        }
    }

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     */
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is DayVH -> holder.b.dayLabel.text = (getItem(position) as HistoryItem.Day).label
            is ImageVH -> holder.bind((getItem(position) as HistoryItem.Image).path)
            is AiImageVH -> holder.bind(getItem(position) as HistoryItem.AiImage)
            is FileVH -> holder.bind(getItem(position) as HistoryItem.File)
        }
    }

    /**
     * 列表项被回收时清理视图上的临时状态。
     * 复用前必须还原，否则错位显示。
     *
     * @param holder 视图持有者
     */
    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is AiImageVH) holder.release()
        super.onViewRecycled(holder)
    }

    /** `getItem` 是 protected，页面的 SpanSizeLookup 需要用这个公开入口判断当前格的跨度。 */
    fun itemAt(position: Int): HistoryItem = getItem(position)

    /**
     * DayVH 类。
     */
    private class DayVH(val b: ItemHistoryDayBinding) : RecyclerView.ViewHolder(b.root)

    /**
     * ImageVH 类。
     */
    private inner class ImageVH(private val b: ItemHistoryImageBinding) :
        RecyclerView.ViewHolder(b.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param path 路径
         */
        fun bind(path: String) {
            // 缩略图按 360 像素加载，网格里无需原图，省内存
            val bitmap = ImageMessages.load(path, 360)
            if (bitmap == null) {
                b.image.setImageDrawable(null)
                // 加载失败填固定灰底，避免复用时残留上一张图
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
        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         */
        fun bind(item: HistoryItem.AiImage) {
            b.meta.text = item.meta
            val width = b.root.resources.displayMetrics.widthPixels -
                ImageMessages.dp(b.root.context, 48)
            HtmlPreview.bind(b.blockContainer, listOf(item.block), width, onOpenBlock)
        }

        /**
         * 释放相关处理。
         */
        fun release() {
            HtmlPreview.destroyChildren(b.blockContainer)
        }
    }

    /**
     * FileVH 类。
     */
    private inner class FileVH(private val b: ItemHistoryFileBinding) :        RecyclerView.ViewHolder(b.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         */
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
            /**
             * 判断两个条目是否为同一实体。
             * DiffUtil 用它决定移动还是刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             * @return Boolean 类型结果
             */
            override fun areItemsTheSame(oldItem: HistoryItem, newItem: HistoryItem): Boolean =
                when {
                    oldItem is HistoryItem.Day && newItem is HistoryItem.Day -> oldItem.label == newItem.label
                    oldItem is HistoryItem.Image && newItem is HistoryItem.Image -> oldItem.path == newItem.path
                    oldItem is HistoryItem.AiImage && newItem is HistoryItem.AiImage ->
                        oldItem.messageId == newItem.messageId && oldItem.block.code == newItem.block.code
                    oldItem is HistoryItem.File && newItem is HistoryItem.File -> oldItem.path == newItem.path
                    else -> false
                }

            /**
             * 判断同一实体的内容是否变化。
             * DiffUtil 用它决定是否触发局部刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             * @return Boolean 类型结果
             */
            override fun areContentsTheSame(oldItem: HistoryItem, newItem: HistoryItem): Boolean =
                oldItem == newItem
        }
    }
}
