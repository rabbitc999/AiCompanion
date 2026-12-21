package com.rabbitc.aicompanion.ui.chat

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.databinding.ItemChatListBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 隐藏会话页的一行：复用消息列表的卡片样式，但没有侧滑动作——
 * 点按只是进去聊天、仍保持隐藏；长按给「恢复并打开」的主动恢复入口。
 */
class HiddenConversationAdapter(
    private val onOpen: (ConversationRow) -> Unit,
    private val onLongPress: (ConversationRow, android.view.View) -> Unit,
) : ListAdapter<ConversationRow, HiddenConversationAdapter.VH>(DIFF) {

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return VH 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemChatListBinding.inflate(LayoutInflater.from(parent.context), parent, false))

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
    inner class VH(private val b: ItemChatListBinding) : RecyclerView.ViewHolder(b.root) {

        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         */
        fun bind(item: ConversationRow) {
            when (item) {
                is ConversationRow.Single -> {
                    val row = item.row
                    AvatarLoader.bind(b.avatar, row.companionId, row.avatarRef)
                    b.name.text = row.companionName
                    b.preview.text = row.lastMessage
                        ?.let { RichContent.preview(it, 60) }
                        ?.takeIf { it.isNotBlank() }
                        ?: "还没有聊天，去打个招呼吧"
                    b.time.text = formatTime(row.updatedAt)
                }
                is ConversationRow.Hidden -> Unit // 这一页只放单聊，不再套一层聚合行
            }
            b.unreadBadge.isVisible = item.unreadCount > 0
            if (item.unreadCount > 0) {
                b.unreadBadge.text = if (item.unreadCount > 99) "99+" else item.unreadCount.toString()
            }
            b.front.setOnClickListener { onOpen(item) }
            b.front.setOnLongClickListener {
                onLongPress(item, b.front)
                true
            }
        }
    }

    /** 与主列表保持一致：今天 HH:mm，昨天「昨天」，更早 MM-dd。 */
    private fun formatTime(time: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = time }
        val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        if (sameDay) return TIME.format(Date(time))
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val isYesterday = yesterday.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            yesterday.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        return if (isYesterday) "昨天" else DATE.format(Date(time))
    }

    companion object {
        private val TIME = SimpleDateFormat("HH:mm", Locale.getDefault())
        private val DATE = SimpleDateFormat("MM-dd", Locale.getDefault())

        private val DIFF = object : DiffUtil.ItemCallback<ConversationRow>() {
            /**
             * 判断两个条目是否为同一实体。
             * DiffUtil 用它决定移动还是刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             * @return Boolean 类型结果
             */
            override fun areItemsTheSame(oldItem: ConversationRow, newItem: ConversationRow): Boolean =
                oldItem is ConversationRow.Single && newItem is ConversationRow.Single &&
                    oldItem.row.companionId == newItem.row.companionId

            /**
             * 判断同一实体的内容是否变化。
             * DiffUtil 用它决定是否触发局部刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             * @return Boolean 类型结果
             */
            override fun areContentsTheSame(oldItem: ConversationRow, newItem: ConversationRow): Boolean =
                oldItem == newItem
        }
    }
}
