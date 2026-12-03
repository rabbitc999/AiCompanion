package com.rabbitc.aicompanion.ui.chat

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.db.ChatListRow
import com.rabbitc.aicompanion.databinding.ItemChatListBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 消息列表适配器：头像 + 名字 + 最近一条消息 + 时间。 */
class ConversationListAdapter(
    private val onClick: (ChatListRow) -> Unit,
) : ListAdapter<ChatListRow, ConversationListAdapter.VH>(DIFF) {

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("MM-dd", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemChatListBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemChatListBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: ChatListRow) {
            AvatarLoader.bind(b.avatar, row.companionId, row.avatarRef)
            b.name.text = row.companionName
            b.preview.text = row.lastMessage
                ?.replace('\n', ' ')
                ?.take(60)
                ?.takeIf { it.isNotBlank() }
                ?: "还没有聊天，去打个招呼吧"
            b.time.text = formatTime(row.updatedAt)
            b.root.setOnClickListener { onClick(row) }
        }
    }

    /** 今天显示 HH:mm，昨天显示「昨天」，更早显示 MM-dd。 */
    private fun formatTime(time: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = time }
        val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        if (sameDay) return timeFormat.format(Date(time))
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val isYesterday = yesterday.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            yesterday.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        return if (isYesterday) "昨天" else dateFormat.format(Date(time))
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<ChatListRow>() {
            override fun areItemsTheSame(oldItem: ChatListRow, newItem: ChatListRow) =
                oldItem.companionId == newItem.companionId

            override fun areContentsTheSame(oldItem: ChatListRow, newItem: ChatListRow) =
                oldItem == newItem
        }
    }
}
