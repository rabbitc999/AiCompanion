package com.rabbitc.aicompanion.ui.chat

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.db.GroupListRow
import com.rabbitc.aicompanion.databinding.ItemChatListBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 消息列表适配器：单聊（头像 + 名字 + 最近一条）与群聊（拼合头像 + 群名（N）+ 「名字：最后一条」）混排。
 */
class ConversationListAdapter(
    private val onOpenSingle: (com.rabbitc.aicompanion.core.data.db.ChatListRow) -> Unit,
    private val onOpenGroup: (GroupListRow) -> Unit,
) : ListAdapter<ConversationRow, ConversationListAdapter.VH>(DIFF) {

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("MM-dd", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemChatListBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemChatListBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: ConversationRow) {
            when (item) {
                is ConversationRow.Single -> {
                    val row = item.row
                    AvatarLoader.bind(b.avatar, row.companionId, row.avatarRef)
                    b.name.text = row.companionName
                    b.preview.text = row.lastMessage
                        ?.replace('\n', ' ')
                        ?.take(60)
                        ?.takeIf { it.isNotBlank() }
                        ?: "还没有聊天，去打个招呼吧"
                    b.time.text = formatTime(row.updatedAt)
                    b.root.setOnClickListener { onOpenSingle(row) }
                }
                is ConversationRow.Group -> {
                    val row = item.row
                    // 列表里一律读缓存文件，**不**现场拼（AGENTS.md §11.9）
                    val cached = ImageMessages.load(row.avatarPath, 100)
                    if (cached != null) {
                        b.avatar.setImageBitmap(cached)
                    } else {
                        b.avatar.setImageResource(com.rabbitc.aicompanion.ui.avatar.AvatarPresets.at(row.conversationId.toInt()))
                    }
                    // 人数口径要和群聊页一致：N 个 AI + 我 = N+1 人，否则列表「（3）」和进去后「4 人」对不上
        b.name.text = "${row.title}（${row.memberCount + 1}）"
                    val who = row.lastSenderName?.takeIf { it.isNotBlank() }
                    b.preview.text = row.lastMessage
                        ?.replace('\n', ' ')
                        ?.let { if (who != null) "$who：$it" else it }
                        ?.take(60)
                        ?.takeIf { it.isNotBlank() }
                        ?: "群里还没人说话，进去起个头"
                    b.time.text = formatTime(row.updatedAt)
                    b.root.setOnClickListener { onOpenGroup(row) }
                }
            }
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
        val DIFF = object : DiffUtil.ItemCallback<ConversationRow>() {
            override fun areItemsTheSame(oldItem: ConversationRow, newItem: ConversationRow): Boolean =
                when {
                    oldItem is ConversationRow.Single && newItem is ConversationRow.Single ->
                        oldItem.row.companionId == newItem.row.companionId
                    oldItem is ConversationRow.Group && newItem is ConversationRow.Group ->
                        oldItem.row.conversationId == newItem.row.conversationId
                    else -> false
                }

            override fun areContentsTheSame(oldItem: ConversationRow, newItem: ConversationRow): Boolean =
                oldItem == newItem
        }
    }
}
