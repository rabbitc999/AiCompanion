package com.rabbitc.aicompanion.ui.chat

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.databinding.ItemMoreEntryBinding
import com.rabbitc.aicompanion.databinding.ItemMorePageBinding

/**
 * 「更多」面板的图标入口：名称 + 图标 + 点击回调。
 *
 * 插件入口用插件包自带的 SVG 渲染成 [bitmap]；固定入口用系统 [drawable]。
 * 两者二选一，adapter 只负责显示，不碰业务。
 */
data class MoreEntry(
    val label: String,
    val bitmap: Bitmap? = null,
    val drawable: Drawable? = null,
    val onClick: () -> Unit,
)

/**
 * 聊天页「更多」面板的分页网格适配器。
 *
 * 把入口按每页 8 个（4 列 × 2 行）切成若干页；每页用 [GridLayout] 铺满 8 格，
 * 不足的补空格，保证左右滑动时每一页高度一致、不会出现半截网格。
 * 本身不画页码指示器——QQ 式面板靠滑动翻页，页码交给外层决定是否显示。
 */
class MorePanelAdapter(
    entries: List<MoreEntry>,
) : RecyclerView.Adapter<MorePanelAdapter.PageViewHolder>() {

    /** 纯分页函数：每页最多 8 个入口；空列表也保留一页空面板。 */
    private val pages: List<List<MoreEntry>> = paginate(entries)

    /**
     * 返回列表项总数。
     * @return Int 类型结果
     */
    override fun getItemCount(): Int = pages.size

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return PageViewHolder 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
        val binding = ItemMorePageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return PageViewHolder(binding)
    }

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     */
    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        holder.bind(pages[position])
    }

    /**
     * PageViewHolder 类。
     */
    class PageViewHolder(
        private val binding: ItemMorePageBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        /** 一页固定铺 8 格：真实入口在前，后面补透明占位保持 4×2 网格稳定。 */
        fun bind(entries: List<MoreEntry>) {
            binding.root.removeAllViews()
            repeat(PAGE_SIZE) { index ->
                val entry = entries.getOrNull(index)
                val cell = ItemMoreEntryBinding.inflate(
                    LayoutInflater.from(binding.root.context), binding.root, false,
                )
                if (entry == null) {
                    cell.root.visibility = View.INVISIBLE
                    cell.root.isClickable = false
                } else {
                    when {
                        entry.bitmap != null -> cell.entryIcon.setImageBitmap(entry.bitmap)
                        entry.drawable != null -> cell.entryIcon.setImageDrawable(entry.drawable)
                    }
                    // 插件自带彩色图标不按主题染色；只有系统单色图标才跟随强调色。
                    if (entry.bitmap == null) {
                        cell.entryIcon.setColorFilter(
                            com.rabbitc.aicompanion.core.theme.ThemeStyle.color(
                                binding.root.context, com.rabbitc.aicompanion.R.attr.mcAccentDeep,
                            ),
                        )
                    }
                    cell.entryLabel.text = entry.label
                    cell.entryRoot.contentDescription = entry.label
                    cell.entryRoot.setOnClickListener { entry.onClick() }
                }
                binding.root.addView(cell.root)
            }
        }
    }

    companion object {
        const val PAGE_SIZE = 8

        /**
         * 把入口切成每页最多 [PAGE_SIZE] 个；空列表保留一页空面板，避免展开后一片空白。
         * 纯函数便于 JVM 单测，不持有 View / Context。
         */
        internal fun <T> paginate(items: List<T>): List<List<T>> =
            items.chunked(PAGE_SIZE).ifEmpty { listOf(emptyList()) }
    }
}
