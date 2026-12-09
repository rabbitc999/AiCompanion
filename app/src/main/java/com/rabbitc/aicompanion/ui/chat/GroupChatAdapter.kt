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
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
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
    private val onLongPress: (MessageEntity, View) -> Unit,
    private val onOpenImage: (String) -> Unit,
    private val onOpenFile: (String) -> Unit,
    private val onOpenBlock: (RichContent.Block) -> Unit,
    /** 点引用块：跳到被引用那条原消息。 */
    private val onQuoteClick: (MessageEntity) -> Unit = {},
    /** 点转发卡片：打开只读详情页。 */
    private val onOpenForward: (String) -> Unit = {},
) : ListAdapter<MessageEntity, GroupChatAdapter.VH>(DIFF) {

    /** 多选模式：显示勾选框，点整行切换选中。 */
    var selectMode = false
        private set

    var selectedIds: Set<Long> = emptySet()
        private set

    var onToggleSelect: ((MessageEntity) -> Unit)? = null

    fun setSelectMode(enabled: Boolean) {
        if (selectMode == enabled) return
        selectMode = enabled
        notifyDataSetChanged()
    }

    fun setSelectedIds(ids: Set<Long>) {
        if (selectedIds == ids) return
        selectedIds = ids
        notifyDataSetChanged()
    }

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
            b.selectionCheck.isVisible = false
            b.selectionCheck.setOnClickListener(null)
            b.messageRow.setOnClickListener(null)
            b.bubble.setOnClickListener(null)
            if (isSystem) {
                b.systemText.text = msg.content
                b.root.setOnLongClickListener {
                    if (msg.id > 0) onLongPress(msg, b.root)
                    true
                }
                ForwardCardBinder.hide(b.forwardCard)
                return
            }

            // 转发的聊天记录：整条画成卡片，靠右（自己转发的），不进群聊的成员头像 / 名字逻辑
            val forward = if (msg.role == ForwardSnapshot.ROLE) ForwardSnapshot.decode(msg.content) else null
            if (forward != null) {
                bindForward(msg, forward, onOpenForward)
                return
            }
            ForwardCardBinder.hide(b.forwardCard)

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

            // 引用块：快照渲染，原消息删了也不会空
            val hasQuote = msg.quoteContent.isNotBlank()
            b.quoteBlock.isVisible = hasQuote
            if (hasQuote) {
                b.quoteHeader.text = quoteHeader(msg)
                b.quoteText.text = msg.quoteContent
                b.quoteJump.isVisible = msg.quoteId > 0
                b.quoteBlock.setOnClickListener {
                    if (selectMode) onToggleSelect?.invoke(msg) else onQuoteClick(msg)
                }
                stretchQuoteBlock(b.quoteBlock, b.bubble)
            } else {
                b.quoteBlock.setOnClickListener(null)
            }
            (b.quoteBlock.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin =
                ImageMessages.dp(b.root.context, if (hasText && hasQuote) 6 else 0)
            b.quoteBlock.requestLayout()

            b.bubble.isVisible = hasText || hasQuote

            // 多选勾选框：只对真实消息显示。
            // 勾选框占 36dp，气泡 maxWidth 同步收窄，避免长消息把勾选框顶出屏幕。
            val selectable = selectMode && msg.id > 0 && !isSystem
            b.content.maxWidth = ImageMessages.dp(b.root.context, if (selectMode) 200 else 244)
            b.quoteHeader.maxWidth = ImageMessages.dp(b.root.context, if (selectMode) 168 else 200)
            b.quoteText.maxWidth = ImageMessages.dp(b.root.context, if (selectMode) 168 else 200)
            b.selectionCheck.isVisible = selectable
            if (selectable) {
                val checked = msg.id in selectedIds
                b.selectionBox.setBackgroundResource(
                    if (checked) R.drawable.bg_check_circle_on else R.drawable.bg_check_circle_off,
                )
                b.selectionTick.isVisible = checked
            }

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

            // 勾选框是 messageArea 里的浮层（钉在屏幕最左），不是 messageRow 的子 View，
            // 重建消息行时不要再 addView 它；只让行让出左侧空间，避免气泡压住勾选框。
            b.messageRow.removeAllViews()
            b.messageRow.setPadding(
                if (selectMode) (40 * density).toInt() else 0,
                b.messageRow.paddingTop,
                b.messageRow.paddingRight,
                b.messageRow.paddingBottom,
            )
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
            // 整行、气泡本体、勾选框都可点选：勾选框是浮层，不在 messageRow 里，得单独接点击
            val click = if (selectable) View.OnClickListener { onToggleSelect?.invoke(msg) } else null
            b.messageRow.setOnClickListener(click)
            b.selectionCheck.setOnClickListener(click)
            b.bubble.setOnClickListener(click)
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
                    onOpen = { path ->
                        if (selectMode) onToggleSelect?.invoke(msg) else onOpenImage(path)
                    },
                    onLongPress = { view ->
                        if (selectMode) onToggleSelect?.invoke(msg) else onLongPress(msg, view)
                    },
                )
            }
            FileCards.bind(b.fileCards, attachments, isUser, onOpenFile)

            if (rich.blocks.isEmpty() || isStreaming) {
                b.codeContainer.isVisible = false
                HtmlPreview.destroyChildren(b.codeContainer)
            } else {
                HtmlPreview.bind(b.codeContainer, rich.blocks, ImageMessages.dp(b.root.context, 220), onOpenBlock)
            }

            // 群聊同样补到文字气泡本体：只绑容器时，点在正文上可能不弹菜单。
            // anchor 传被长按的那个 View，菜单才会贴着气泡弹；图片 / system 行走各自回调。
            // 多选模式下长按等同于点一下：勾上 / 取消。
            val longPressBubble = { anchor: View ->
                if (msg.id > 0) {
                    if (selectMode) onToggleSelect?.invoke(msg) else onLongPress(msg, anchor)
                }
                true
            }
            b.bubble.setOnLongClickListener { longPressBubble(if (hasText) b.bubble else b.bubbleContainer) }
            b.bubbleContainer.setOnLongClickListener { longPressBubble(b.bubbleContainer) }
        }

        /** 群聊里的转发消息：隐藏普通气泡与成员头像，只画卡片 + 我的头像。 */
        private fun bindForward(
            msg: MessageEntity,
            snapshot: ForwardSnapshot,
            onOpenForward: (String) -> Unit,
        ) {
            b.systemText.isVisible = false
            b.bubble.isVisible = false
            b.imageGrid.isVisible = false
            b.fileCards.isVisible = false
            b.codeContainer.isVisible = false
            b.senderName.isVisible = false
            b.typingHint.isVisible = false
            b.avatarAi.isVisible = false
            b.avatarUser.isVisible = true
            UserAvatarStore.bind(b.avatarUser, b.root.context)

            b.messageRow.gravity = Gravity.END
            b.bubbleContainer.gravity = Gravity.END

            val selectable = selectMode && msg.id > 0
            b.selectionCheck.isVisible = selectable
            if (selectable) {
                val checked = msg.id in selectedIds
                b.selectionBox.setBackgroundResource(
                    if (checked) R.drawable.bg_check_circle_on else R.drawable.bg_check_circle_off,
                )
                b.selectionTick.isVisible = checked
            }
            val click = if (selectable) View.OnClickListener { onToggleSelect?.invoke(msg) } else null
            b.messageRow.setOnClickListener(click)
            b.selectionCheck.setOnClickListener(click)

            ForwardCardBinder.bind(
                card = b.forwardCard,
                snapshot = snapshot,
                onClick = { onOpenForward(msg.content) },
                selectable = selectable,
                onToggleSelect = { onToggleSelect?.invoke(msg) },
            )
        }
    }

    /**
     * 引用块宽度回填成气泡内容宽度：块背景跟气泡一致，只靠左侧竖线标记引用范围，
     * 右侧箭头贴到内容区右边；两边各留气泡自己的 padding。
     *
     * 必须用 `doOnNextLayout`，不能用 `doOnLayout`：holder 复用时若气泡已经 layout 过、
     * 且当时没有 pending layout，`doOnLayout` 会立刻拿**上一条消息**的宽度回填，
     * 等新正文把气泡撑宽后块就停在旧宽度上（表现：引用块右边比气泡短一截）。
     */
    private fun stretchQuoteBlock(block: View, bubble: View) {
        val lp = block.layoutParams
        if (lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            block.layoutParams = lp
        }
        bubble.doOnNextLayout {
            val inner = bubble.width - bubble.paddingStart - bubble.paddingEnd
            if (inner > 0 && block.layoutParams.width != inner) {
                block.layoutParams = block.layoutParams.apply { width = inner }
            }
        }
    }

    /** 引用块抬头：「发送者 HH:mm」。 */
    private fun quoteHeader(msg: MessageEntity): String {
        val time = if (msg.quoteTime > 0) {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(msg.quoteTime))
        } else {
            ""
        }
        return listOf(msg.quoteSender, time).filter { it.isNotBlank() }.joinToString(" ")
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
                    oldItem.attachmentIds == newItem.attachmentIds &&
                    oldItem.quoteId == newItem.quoteId &&
                    oldItem.quoteSender == newItem.quoteSender &&
                    oldItem.quoteTime == newItem.quoteTime &&
                    oldItem.quoteContent == newItem.quoteContent
        }
    }
}
