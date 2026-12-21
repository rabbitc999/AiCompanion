package com.rabbitc.aicompanion.ui.favorites

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.databinding.ItemFavoriteSendBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 「发送收藏」列表：左边勾选圈 + 右边发送者 / 时间 / 正文快照。
 *
 * 单选模式（一次只发一条），所以只维护一个选中 id；点整行切换选中。
 * 适配器只负责画，选中状态由页面持有。
 */
class FavoriteSendAdapter(
    private val onPick: (FavoriteEntity) -> Unit,
) : ListAdapter<FavoriteEntity, FavoriteSendAdapter.VH>(DIFF) {

    /** 当前选中的收藏 id；0 = 没选。 */
    var selectedId: Long = 0L
        private set

    /**
     * 选择相关处理。
     *
     * @param id 标识
     */
    fun select(id: Long) {
        if (selectedId == id) return
        val old = selectedId
        selectedId = id
        notifyIdChanged(old)
        notifyIdChanged(id)
    }

    /** 收藏被删 / 重新筛选后丢掉已不存在的选中，避免把不存在的条目发出去。 */
    fun retainOnly(ids: Collection<Long>) {
        if (selectedId != 0L && selectedId !in ids) {
            val old = selectedId
            selectedId = 0L
            notifyIdChanged(old)
        }
    }

    /**
     * notifyIdChanged相关处理。
     *
     * @param id 标识
     */
    private fun notifyIdChanged(id: Long) {
        if (id == 0L) return
        val index = currentList.indexOfFirst { it.id == id }
        if (index >= 0) notifyItemChanged(index)
    }

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return VH 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemFavoriteSendBinding.inflate(LayoutInflater.from(parent.context), parent, false))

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
    inner class VH(private val b: ItemFavoriteSendBinding) : RecyclerView.ViewHolder(b.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         */
        fun bind(item: FavoriteEntity) {
            b.sender.text = item.senderName.ifBlank { "我" }
            b.time.text = timeLabel(item)
            b.content.text = item.content

            val checked = item.id == selectedId
            b.selectionBox.setBackgroundResource(
                if (checked) R.drawable.bg_check_circle_on else R.drawable.bg_check_circle_off,
            )
            b.selectionTick.isVisible = checked

            b.root.setOnClickListener { onPick(item) }
        }
    }

    /** 卡片上显示收藏时间（收藏夹也是按它倒序），不是原消息时间。 */
    private fun timeLabel(item: FavoriteEntity): String {
        val at = if (item.savedAt > 0) item.savedAt else item.createdAt
        if (at <= 0) return ""
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = at }
        val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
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
