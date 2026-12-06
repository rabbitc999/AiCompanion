package com.rabbitc.aicompanion.ui.chat

import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.databinding.ItemMessageGroupBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore

/**
 * 群聊消息列表（AGENTS.md §11.10）。
 *
 * 与单聊 [MessageAdapter] 的差别只在「谁说的」：
 * - 每条成员消息上方 12sp 灰字显示 senderName（自己那条不显示）；
 * - 头像按 senderId 取对应角色；
 * - system 消息居中灰字小胶囊；
 * - 正在流式的那条用「正在输入…」状态兜底。
 */
class GroupChatAdapter(
    private val companionAvatars: () -> Map<Long, Pair<Long, String?>>,
    private val onLongPress: (MessageEntity) -> Unit,
    private val onOpenImage: (String) -> Unit,
    private val onOpenFile: (String) -> Unit,
    private val onOpenBlock: (RichContent.Block) -> Unit,
) : ListAdapter<MessageEntity, GroupChatAdapter.VH>(DIFF) {

    var attachmentPaths: Map<Long, String> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemMessageGroupBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    override fun onViewRecycled(holder: VH) {
        HtmlPreview.destroyChildren(holder.b.codeContainer)
        super.onViewRecycled(holder)
    }

    /** 流式中的那条（id = -1 的临时消息）在气泡里显示文字本身，标题用「XX 正在输入…」。 */
    inner class VH(val b: ItemMessageGroupBinding) : RecyclerView.ViewHolder(b.root) {

        fun bind(msg: MessageEntity) {
            val isStreaming = msg.id <= 0
            val isUser = msg.role == "user"
            val isSystem = msg.role == "system"

            b.systemText.isVisible = isSystem
            b.messageRow.isVisible = !isSystem
            b.typingHint.isVisible = false
            if (isSystem) {
                b.systemText.text = msg.content
                b.root.setOnLongClickListener {
                    if (msg.id > 0) onLongPress(msg)
                    true
                }
                return
            }

            val rich = if (isStreaming) {
                RichContent.Parsed(RichContent.normalize(msg.content), emptyList())
            } else {
                RichContent.parse(msg.content)
            }
            val hasText = rich.text.isNotBlank()
            b.content.text = linkifyMentions(rich.text, b.root.context)
            b.content.setTextColor(
                ContextCompat.getColor(b.root.context, if (isUser) R.color.white else R.color.qq_text),
            )
            b.bubble.setBackgroundResource(if (isUser) R.drawable.bg_bubble_user else R.drawable.bg_bubble_ai)
            b.bubble.isVisible = hasText
            b.favIcon.isVisible = msg.favorite && hasText

            // 容器内部按发送方向贴边，文字气泡不会因为下面的图片更宽而留在左边。
            b.bubbleContainer.gravity = if (isUser) Gravity.END else Gravity.START
            val blockGap = ImageMessages.dp(b.root.context, if (hasText) 8 else 0)
            (b.imageGrid.layoutParams as? android.widget.LinearLayout.LayoutParams)?.topMargin = blockGap
            (b.fileCards.layoutParams as? android.widget.LinearLayout.LayoutParams)?.topMargin = blockGap
            (b.codeContainer.layoutParams as? android.widget.LinearLayout.LayoutParams)?.topMargin = blockGap
            b.imageGrid.requestLayout()
            b.fileCards.requestLayout()
            b.codeContainer.requestLayout()

            val sender = if (isStreaming) "（生成中）" else msg.senderName
            b.senderName.isVisible = !isUser && sender.isNotBlank()
            b.senderName.text = sender
            b.typingHint.isVisible = isStreaming
            b.typingHint.text = "正在输入…"
            b.typingHint.gravity = MessageAlignment.hintGravity(isUser)

            // ---- 一行里只放「一个头像 + 气泡」，顺序按谁说的重排 ----
            //
            // 只用 gravity 切左右**不够**：gravity=END 只是把整行内容整体推到右边，
            // 行内「头像在前、气泡在后」的顺序不变，于是自己那行会变成「头像在左、气泡在右」——正好反了。
            // 所以每次 bind 都按「谁说的」重建这一行的子 View：
            //   成员发言：avatar → bubbleContainer   （头像贴气泡左边）
            //   自己发言：bubbleContainer → avatar   （气泡贴左、头像在最右）
            //
            // 注意：**不要先 removeView 再指望复用原来的 layoutParams** —— 摘下再挂回时参数会被父布局
            // 重置成默认值（宽高就变了）。这里每次都用新建的 LayoutParams，彻底避开这个坑。
            val density = b.root.resources.displayMetrics.density
            val avatarSize = (36 * density).toInt()
            val gap = (8 * density).toInt()

            val avatar = if (isUser) b.avatarUser else b.avatarAi
            val hidden = if (isUser) b.avatarAi else b.avatarUser
            hidden.visibility = View.GONE
            avatar.visibility = View.VISIBLE

            b.messageRow.removeAllViews()
            val avatarLp = android.widget.LinearLayout.LayoutParams(avatarSize, avatarSize).apply {
                gravity = Gravity.TOP
            }
            // 气泡 wrap_content；只在朝向头像的那一侧留 8dp
            val bubbleLp = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (isUser) marginEnd = gap else marginStart = gap
            }

            if (isUser) {
                b.messageRow.addView(b.bubbleContainer, bubbleLp)
                b.messageRow.addView(avatar, avatarLp)
            } else {
                b.messageRow.addView(avatar, avatarLp)
                b.messageRow.addView(b.bubbleContainer, bubbleLp)
            }
            // 左右贴边：行里只剩「气泡 + 头像」两个可见子 View，gravity 才能把整组推到正确的一侧。
            // **不要用 Gravity.END**（0x800005 按位与后是 0x05，LinearLayout 不认），见 MessageAlignment。
            b.messageRow.gravity = if (isUser) {
                MessageAlignment.GRAVITY_END or Gravity.TOP
            } else {
                MessageAlignment.GRAVITY_START or Gravity.TOP
            }
            // 群聊像 QQ 群：默认头像按 senderId 稳定分配，自定义头像优先
            val avatars = companionAvatars()
            val (id, ref) = avatars[msg.senderId] ?: (msg.senderId to null)
            AvatarLoader.bind(b.avatarAi, id, ref)
            UserAvatarStore.bind(b.avatarUser, b.root.context)

            val attachments = msg.attachmentIds.split(",")
                .mapNotNull { it.trim().toLongOrNull() }
                .mapNotNull { attachmentPaths[it] }
                .filter { it.isNotBlank() }
            val images = attachments.filter(FileCards::isImage)
            if (images.isEmpty()) {
                b.imageGrid.isVisible = false
            } else {
                ImageMessages.render(
                    container = b.imageGrid,
                    paths = images,
                    maxWidthPx = ImageMessages.dp(b.root.context, 210),
                    onOpen = onOpenImage,
                    onLongPress = { if (msg.id > 0) onLongPress(msg) },
                )
            }
            FileCards.bind(b.fileCards, attachments, isUser, onOpenFile)

            if (rich.blocks.isEmpty() || isStreaming) {
                b.codeContainer.isVisible = false
                HtmlPreview.destroyChildren(b.codeContainer)
            } else {
                HtmlPreview.bind(b.codeContainer, rich.blocks, ImageMessages.dp(b.root.context, 220), onOpenBlock)
            }

            b.bubbleContainer.setOnLongClickListener {
                if (msg.id > 0) onLongPress(msg)
                true
            }
        }
    }

    private fun linkifyMentions(text: String, context: android.content.Context): CharSequence {
        if (!text.contains('@') && !text.contains('＠')) return text
        val sp = SpannableString(text)
        val color = ThemeStyle.color(context, R.attr.mcAccent)
        Regex("[@＠]([\\p{L}\\p{N}_]{1,20})").findAll(text).forEach { match ->
            sp.setSpan(ForegroundColorSpan(color), match.range.first, match.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(StyleSpan(Typeface.NORMAL), match.range.first, match.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sp
    }


    private companion object {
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
