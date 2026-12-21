package com.rabbitc.aicompanion.ui.favorites

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.databinding.ItemFavoriteBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 收藏夹列表：发信人 + 收藏时间 + 正文快照。
 *
 * 普通模式点整卡复制、右侧爱心移除；「管理」模式左侧出现勾选框，点整卡切换选中，
 * 批量删除由页面统一执行。和消息页多选一样，适配器只负责画，选中状态由页面持有。
 */
class FavoritesAdapter(
    private val onCopy: (FavoriteEntity) -> Unit,
    private val onRemove: (FavoriteEntity) -> Unit,
    /** 长按：弹出「复制 / 删除」二选一；管理模式下长按等同勾选。 */
    private val onLongPress: (FavoriteEntity) -> Unit = {},
) : ListAdapter<FavoriteEntity, FavoritesAdapter.VH>(DIFF) {

    var selectionMode = false
        private set

    private val selected = linkedSetOf<Long>()

    /** 勾选变化 / 模式切换时通知页面刷新底部操作栏。 */
    var onSelectionChanged: (() -> Unit)? = null

    /**
     * 设置选中态Mode。
     *
     * @param enabled 是否启用
     */
    fun setSelectionMode(enabled: Boolean) {
        if (selectionMode == enabled) return
        selectionMode = enabled
        if (!enabled) selected.clear()
        notifyDataSetChanged()
        onSelectionChanged?.invoke()
    }

    /**
     * 选中项Ids相关处理。
     * @return List<Long> 类型结果
     */
    fun selectedIds(): List<Long> = selected.toList()

    /**
     * 切换相关处理。
     *
     * @param item 条目
     */
    fun toggle(item: FavoriteEntity) {
        if (!selected.remove(item.id)) selected.add(item.id)
        val index = currentList.indexOfFirst { it.id == item.id }
        if (index >= 0) notifyItemChanged(index)
        onSelectionChanged?.invoke()
    }

    /** 全选所有收藏（可能跨页）；页码只负责显示，不影响批量操作范围。 */
    fun selectAll(ids: Collection<Long>) {
        selected.addAll(ids)
        notifyDataSetChanged()
        onSelectionChanged?.invoke()
    }

    /** 收藏被删 / 刷新后丢掉不存在的勾选，避免批量操作打到看不见的条目。 */
    fun retainOnly(ids: Collection<Long>) {
        if (selected.retainAll(ids.toSet())) {
            notifyDataSetChanged()
            onSelectionChanged?.invoke()
        }
    }

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return VH 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemFavoriteBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     */
    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    /**
     * VH 类。
     */
    inner class VH(private val b: ItemFavoriteBinding) : RecyclerView.ViewHolder(b.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         */
        fun bind(item: FavoriteEntity) {
            b.sender.text = item.senderName.ifBlank { "我" }
            b.time.text = timeLabel(item)
            b.content.text = item.content

            b.selectionCheck.isVisible = selectionMode
            val checked = item.id in selected
            b.selectionBox.setBackgroundResource(
                if (checked) R.drawable.bg_check_circle_on else R.drawable.bg_check_circle_off,
            )
            b.selectionTick.isVisible = checked
            // 管理模式只做批量删除，右侧爱心先收起来，免得和勾选打架
            b.btnRemove.isVisible = !selectionMode

            b.root.setOnClickListener {
                if (selectionMode) toggle(item) else onCopy(item)
            }
            b.root.setOnLongClickListener {
                if (selectionMode) toggle(item) else onLongPress(item)
                true
            }
            b.btnRemove.setOnClickListener { onRemove(item) }
        }
    }

    /** 收藏夹按「收藏时间」排序，卡片上显示的也是收藏时间，不是原消息时间。 */
    private fun timeLabel(item: FavoriteEntity): String {
        val at = if (item.savedAt > 0) item.savedAt else item.createdAt
        if (at <= 0) return ""
        val now = java.util.Calendar.getInstance()
        val then = java.util.Calendar.getInstance().apply { timeInMillis = at }
        val sameYear = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR)
        val pattern = if (sameYear) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(at))
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<FavoriteEntity>() {
            /**
             * 判断两个条目是否为同一实体。
             * DiffUtil 用它决定移动还是刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
            override fun areItemsTheSame(oldItem: FavoriteEntity, newItem: FavoriteEntity) =
                oldItem.id == newItem.id

            /**
             * 判断同一实体的内容是否变化。
             * DiffUtil 用它决定是否触发局部刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
            override fun areContentsTheSame(oldItem: FavoriteEntity, newItem: FavoriteEntity) =
                oldItem == newItem
        }
    }
}
