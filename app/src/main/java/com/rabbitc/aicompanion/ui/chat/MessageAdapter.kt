package com.rabbitc.aicompanion.ui.chat

import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.databinding.ItemMessageBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore

/**
 * 消息列表适配器（QQ 单聊样式）。
 *
 * 角色消息：圆角矩形头像在左 + 白气泡；用户消息：蓝气泡 + 头像在最右。
 * 布局里把两个头像与气泡排在同一行，靠根布局的 gravity 切换左右贴边：
 * - `START`：头像(左) → 气泡
 * - `END`：气泡 → 头像(右)
 *
 * 长按消息回调交给 Activity 弹出「收藏 / 复制 / 重新生成 / 标记记忆」。
 */
class MessageAdapter(
    private val onLongPress: (MessageEntity) -> Unit,
) : ListAdapter<MessageEntity, MessageAdapter.VH>(DIFF) {

    /** 当前角色 id，用于挑选头像。set 时重绘列表。 */
    var companionId: Long = 0L
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_AVATAR)
        }

    /** 当前角色的头像引用（预设下标或 file: 路径）；为空时按 [companionId] 自动分配。 */
    var companionAvatarRef: String? = null
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_AVATAR)
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_AVATAR)) {
            holder.bindAvatar()
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    inner class VH(private val b: ItemMessageBinding) : RecyclerView.ViewHolder(b.root) {

        fun bindAvatar() {
            AvatarLoader.bind(b.avatarAi, companionId, companionAvatarRef)
            // 「我」的头像支持用户在设置页自定义，没有自定义时回落默认矢量人像
            UserAvatarStore.bind(b.avatarUser, b.root.context)
        }

        fun bind(msg: MessageEntity) {
            val isUser = msg.role == "user"
            bindAvatar()

            b.content.text = msg.content
            b.content.setTextColor(
                ContextCompat.getColor(
                    b.root.context,
                    if (isUser) R.color.white else R.color.qq_text,
                ),
            )
            b.bubble.setBackgroundResource(
                if (isUser) R.drawable.bg_bubble_user else R.drawable.bg_bubble_ai,
            )
            b.favIcon.isVisible = msg.favorite

            // 用户消息整体靠右，角色消息整体靠左
            b.root.gravity = if (isUser) Gravity.END else Gravity.START
            b.avatarAi.isVisible = !isUser
            b.avatarUser.isVisible = isUser

            val images = msg.attachmentIds.split(",").filter { it.isNotBlank() }
            b.attachHint.isVisible = images.isNotEmpty()
            if (images.isNotEmpty()) b.attachHint.text = "🖼️ ${images.size} 张图片"

            b.bubbleContainer.setOnLongClickListener {
                // 流式临时消息（id = -1）不参与操作
                if (msg.id > 0) onLongPress(msg)
                true
            }
        }
    }

    private companion object {
        const val PAYLOAD_AVATAR = "avatar"

        val DIFF = object : DiffUtil.ItemCallback<MessageEntity>() {
            override fun areItemsTheSame(oldItem: MessageEntity, newItem: MessageEntity) =
                oldItem.id == newItem.id && oldItem.role == newItem.role

            override fun areContentsTheSame(oldItem: MessageEntity, newItem: MessageEntity) =
                oldItem.content == newItem.content &&
                    oldItem.favorite == newItem.favorite &&
                    oldItem.attachmentIds == newItem.attachmentIds
        }
    }
}
