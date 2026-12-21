package com.rabbitc.aicompanion.ui.chat

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.chat.ChatDisplayPolicy
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.core.mood.MoodDirective
import com.rabbitc.aicompanion.core.relation.RelationDirective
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
 * 长按消息回调交给 Activity 弹出会话操作菜单（复制 / 引用 / 收藏 / 多选 …）；
 * 多选模式只负责画勾选框，选中状态由 Activity 维护。
 */
class MessageAdapter(
    private val onLongPress: (MessageEntity, View) -> Unit,
    private val onOpenImage: (String) -> Unit,
    private val onOpenFile: (String) -> Unit,
    private val onOpenBlock: (RichContent.Block) -> Unit,
    /** 点引用块：跳到被引用那条原消息。 */
    private val onQuoteClick: (MessageEntity) -> Unit = {},
    /** 点转发卡片：打开只读详情页。 */
    private val onOpenForward: (String) -> Unit = {},
) : ListAdapter<MessageEntity, MessageAdapter.VH>(DIFF) {

    /** 多选模式：显示勾选框，点整行切换选中。 */
    var selectMode = false
        private set

    /** 当前勾选的消息 id（由 Activity 维护，适配器只负责画）。 */
    var selectedIds: Set<Long> = emptySet()
        private set

    var onToggleSelect: ((MessageEntity) -> Unit)? = null

    /**
     * 设置SelectMode。
     *
     * @param enabled 是否启用
     */
    fun setSelectMode(enabled: Boolean) {
        if (selectMode == enabled) return
        selectMode = enabled
        notifyDataSetChanged()
    }

    /**
     * 设置选中项Ids。
     *
     * @param ids ids
     */
    fun setSelectedIds(ids: Set<Long>) {
        if (selectedIds == ids) return
        selectedIds = ids
        notifyDataSetChanged()
    }

    /** 当前角色 id，用于挑选头像。set 时重绘列表。 */
    var companionId: Long = 0L
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_AVATAR)
        }

    /** 附件 id → 本地文件路径。消息里存的是附件 id（不是路径），靠这张表还原成真图。 */
    var attachmentPaths: Map<Long, String> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    /** 当前角色的头像引用（预设下标或 file: 路径）；为空时按 [companionId] 自动分配。 */
    var companionAvatarRef: String? = null
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_AVATAR)
        }

    /**
     * 「已读」落在哪一条用户消息上（消息 id）；-1 表示不显示。
     *
     * 只存布尔不够：连发多条时 DiffUtil 只重绑新增项，旧消息会停留在「它曾是最新一条」
     * 时的已读状态不刷新，于是好几条都挂着「已读」。改成显式记目标 id，由列表提交方
     * 每次算出最新用户消息 id 传进来；id 一变就全量重绑，把旧的已读清掉。
     */
    var readReceiptTargetId: Long = -1L
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    /** 批量应用显示偏好期间抑制逐个 setter 的重绑，最后统一刷一次（见 [applyDisplayPrefs]）。 */
    private var batchingDisplayPrefs = false

    /**
     * onDisplayPrefsChanged相关处理。
     */
    private fun onDisplayPrefsChanged() {
        if (!batchingDisplayPrefs) notifyItemRangeChanged(0, itemCount)
    }

    /**
     * 隐藏气泡下方的好感度 ± 提示（只管显示，关系数据照常计算落库）。
     * 从关系页改完设置回到聊天页时由 Activity 重设，setter 触发全量重绑让旧消息也立刻消失。
     */
    var hideAffinityHints: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            onDisplayPrefsChanged()
        }

    /** 隐藏气泡下方的心情变化提示；语义同 [hideAffinityHints]。 */
    var hideMoodHints: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            onDisplayPrefsChanged()
        }

    /** 显示时去掉正文末尾标点；数据库里的原文不动。setter 重绑历史气泡。 */
    var stripTrailingPunctuation: Boolean = ChatDisplayPolicy.DEFAULT_STRIP_TRAILING_PUNCTUATION
        set(value) {
            if (field == value) return
            field = value
            onDisplayPrefsChanged()
        }

    /**
     * 一次应用三项显示偏好，整段只重绑一次列表。
     *
     * 从设置页改完开关回到聊天页时三项会一起重设；逐个 setter 各发一次
     * `notifyItemRangeChanged(0, itemCount)`，历史一多就连续重绘几次、明显卡顿。
     * 这里把三次合成一次；值全没变（多数 onResume）时连这一次也省掉。
     */
    fun applyDisplayPrefs(hideAffinity: Boolean, hideMood: Boolean, strip: Boolean) {
        if (hideAffinityHints == hideAffinity &&
            hideMoodHints == hideMood &&
            stripTrailingPunctuation == strip
        ) return
        batchingDisplayPrefs = true
        hideAffinityHints = hideAffinity
        hideMoodHints = hideMood
        stripTrailingPunctuation = strip
        batchingDisplayPrefs = false
        notifyItemRangeChanged(0, itemCount)
    }

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return VH 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     */
    override fun onBindViewHolder(holder: VH, position: Int) {
        // 传上一条的时间进来：这一条要不要加时间分隔，取决于和上一条的间隔
        val previousAt = if (position > 0) getItem(position - 1).createdAt else null
        holder.bind(getItem(position), previousAt)
    }

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     * @param payloads payloads
     */
    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_AVATAR)) {
            holder.bindAvatar(getItem(position))
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    /**
     * 列表项被回收时清理视图上的临时状态。
     * 复用前必须还原，否则错位显示。
     *
     * @param holder 视图持有者
     */
    override fun onViewRecycled(holder: VH) {
        // WebView 持有 Context，列表滚出屏幕不销毁会一直占内存
        HtmlPreview.destroyChildren(holder.b.codeContainer)
        super.onViewRecycled(holder)
    }

    /**
     * VH 类。
     */
    inner class VH(val b: ItemMessageBinding) : RecyclerView.ViewHolder(b.root) {

        /**
         * 绑定头像。
         *
         * @param msg 消息
         */
        fun bindAvatar(msg: MessageEntity) {
            AvatarLoader.bind(b.avatarAi, companionId, companionAvatarRef)
            // 「我」的头像支持用户在设置页自定义，没有自定义时回落默认矢量人像
            UserAvatarStore.bind(b.avatarUser, b.root.context)
        }

        /**
         * 把数据绑定到视图或控件。
         *
         * @param msg 消息
         * @param previousAt previousAt
         */
        fun bind(msg: MessageEntity, previousAt: Long?) {
            val isUser = msg.role == "user"
            bindAvatar(msg)

            // 时间分隔：列表第一条必显示；之后只在间隔超过 5 分钟时另起一组
            val showTime = ChatTimeLabels.startsGroup(previousAt, msg.createdAt)
            b.timeHeader.isVisible = showTime
            if (showTime) b.timeHeader.text = ChatTimeLabels.label(msg.createdAt)

            b.bubble.setOnClickListener(null)
            b.selectionCheck.setOnClickListener(null)
            b.messageRow.updatePadding(left = 0)
            b.toolCallChip.isVisible = false

            // 插件工具调用提示：居中的小气泡，临时消息，不落库也不进 prompt。
            if (msg.role == "tool") {
                b.silenceText.isVisible = false
                b.toolCallChip.isVisible = true
                b.toolCallChip.text = msg.content
                b.bubble.isVisible = false
                b.imageGrid.isVisible = false
                b.fileCards.isVisible = false
                b.codeContainer.isVisible = false
                b.affinityHint.isVisible = false
                b.moodHint.isVisible = false
                b.readReceipt.isVisible = false
                b.avatarAi.isVisible = false
                b.avatarUser.isVisible = false
                b.selectionCheck.isVisible = false
                ForwardCardBinder.hide(b.forwardCard)
                b.messageRow.setOnClickListener(null)
                b.messageRow.gravity = Gravity.CENTER
                b.bubbleContainer.gravity = Gravity.CENTER
                return
            }

            // 一次性说明用 system 临时消息显示：不是 Toast / 横幅，也不落库。
            if (msg.role == "system") {
                b.silenceText.isVisible = true
                b.silenceText.text = msg.content
                b.bubble.isVisible = false
                b.imageGrid.isVisible = false
                b.fileCards.isVisible = false
                b.codeContainer.isVisible = false
                b.affinityHint.isVisible = false
                b.moodHint.isVisible = false
                b.readReceipt.isVisible = false
                b.avatarAi.isVisible = false
                b.avatarUser.isVisible = false
                b.selectionCheck.isVisible = false
                ForwardCardBinder.hide(b.forwardCard)
                b.messageRow.setOnClickListener(null)
                b.messageRow.gravity = Gravity.CENTER
                b.bubbleContainer.gravity = Gravity.CENTER
                return
            }

            // 转发的聊天记录：不是台词，整条显示成一张卡片，点击进只读详情页。
            // 卡片靠右（自己转发的），头像用「我」；多选时整张卡片也可勾选。
            val forward = if (msg.role == ForwardSnapshot.ROLE) ForwardSnapshot.decode(msg.content) else null
            if (forward != null) {
                bindForward(msg, forward, previousAt, onOpenForward)
                return
            }
            ForwardCardBinder.hide(b.forwardCard)

            // 沉默是「发了一条消息」：有占位、没有气泡。关系哨兵也只给客户端看。
            val silenceNote = MoodDirective.silenceNote(msg.content)
            val (displayText, directive) = RelationDirective.parseAndStrip(msg.content)
            val bodyText = if (stripTrailingPunctuation) {
                ChatDisplayPolicy.stripTrailingPunctuation(displayText)
            } else {
                displayText
            }
            b.silenceText.isVisible = silenceNote != null
            if (silenceNote != null) b.silenceText.text = silenceNote
            // 流式临时消息（id = -1）还没写完，围栏可能是半截，先原样当文字显示
            val rich = if (msg.id > 0) {
                RichContent.parse(bodyText)
            } else {
                RichContent.Parsed(RichContent.normalize(bodyText), emptyList())
            }
            val hasText = rich.text.isNotBlank() && silenceNote == null
            b.content.text = rich.text
            b.content.setTextColor(
                ContextCompat.getColor(
                    b.root.context,
                    if (isUser) R.color.white else R.color.qq_text,
                ),
            )
            b.bubble.setBackgroundResource(
                if (isUser) R.drawable.bg_bubble_user else R.drawable.bg_bubble_ai,
            )

            // 引用块：存的是发送时的快照，原消息删了也还在；点一下跳到原消息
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

            // 只发图不打字时，整块文字气泡都不该出现；带引用的消息即使没有正文也要显示引用块
            b.bubble.isVisible = hasText || hasQuote

            // 多选勾选框：只对真实消息显示，system 提示不参与选择。
            // 勾选框要占 36dp，气泡的 maxWidth 同步收窄，否则长消息会把勾选框顶出屏幕外。
            val selectable = selectMode && msg.id > 0 && msg.role != "system"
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
            // 勾选列钉在最左（浮层），消息行让出 40dp，避免气泡压住勾选框
            b.messageRow.updatePadding(left = ImageMessages.dp(b.root.context, if (selectMode) 40 else 0))
            // 整行、气泡本体、勾选框都可点选：勾选框是浮层，不在 messageRow 里，得单独接点击
            val click = if (selectable) View.OnClickListener { onToggleSelect?.invoke(msg) } else null
            b.messageRow.setOnClickListener(click)
            b.selectionCheck.setOnClickListener(click)
            b.bubble.setOnClickListener(click)

            // 用户消息整体靠右，角色消息整体靠左；容器内部也按方向贴边，
            // 否则「文字 + 图片」的用户消息会把文字气泡留在容器左边。
            b.messageRow.gravity = if (isUser) Gravity.END else Gravity.START
            b.bubbleContainer.gravity = if (isUser) Gravity.END else Gravity.START
            b.avatarAi.isVisible = !isUser
            b.avatarUser.isVisible = isUser

            // 文字气泡与下面的图片/代码卡之间留出间距；只有图片时不要多出顶部空白。
            val blockGap = ImageMessages.dp(b.root.context, if (hasText) 8 else 0)
            (b.imageGrid.layoutParams as? android.widget.LinearLayout.LayoutParams)?.topMargin = blockGap
            (b.fileCards.layoutParams as? android.widget.LinearLayout.LayoutParams)?.topMargin = blockGap
            (b.codeContainer.layoutParams as? android.widget.LinearLayout.LayoutParams)?.topMargin = blockGap
            b.imageGrid.requestLayout()
            b.fileCards.requestLayout()
            b.codeContainer.requestLayout()

            // 新消息把 delta 存在字段里；旧消息没有字段值，继续从正文哨兵里读
            val delta = msg.relationDelta.takeIf { it != 0 } ?: (directive?.delta ?: 0)
            b.affinityHint.isVisible = !isUser && !hideAffinityHints && delta != 0
            if (delta != 0) {
                b.affinityHint.text = if (delta > 0) "好感度 +$delta" else "好感度 $delta"
                b.affinityHint.setTextColor(
                    if (delta > 0) {
                        ThemeStyle.color(b.root.context, R.attr.mcAccent)
                    } else {
                        ContextCompat.getColor(b.root.context, R.color.qq_danger)
                    },
                )
            }

            // 情绪和好感度一样只挂在 AI 气泡下；没有变化不占行
            b.moodHint.isVisible = !isUser && !hideMoodHints && msg.moodHint.isNotBlank()
            if (b.moodHint.isVisible) b.moodHint.text = msg.moodHint

            // 只落在列表提交方指定的那一条用户消息上（一般是最新一条真实用户消息）。
            // 目标 id 变化时 setter 会全量重绑，旧消息的已读标记随之清掉。
            b.readReceipt.isVisible = isUser && msg.id > 0 && msg.id == readReceiptTargetId

            val attachments = msg.attachmentIds.split(",")
                .mapNotNull { it.trim().toLongOrNull() }
                .mapNotNull { attachmentPaths[it] }
                .filter { it.isNotBlank() }
            val images = attachments.filter(FileCards::isImage)
            if (images.isEmpty()) {
                b.imageGrid.isVisible = false
            } else {
                val maxWidth = ImageMessages.dp(b.root.context, 210)
                ImageMessages.render(
                    container = b.imageGrid,
                    paths = images,
                    maxWidthPx = maxWidth,
                    onOpen = { path ->
                        if (selectMode) onToggleSelect?.invoke(msg) else onOpenImage(path)
                    },
                    onLongPress = { view ->
                        if (msg.id > 0) {
                            if (selectMode) onToggleSelect?.invoke(msg) else onLongPress(msg, view)
                        }
                    },
                )
            }
            FileCards.bind(b.fileCards, attachments, isUser, onOpenFile)

            if (rich.blocks.isEmpty()) {
                b.codeContainer.isVisible = false
                HtmlPreview.destroyChildren(b.codeContainer)
            } else {
                val blockWidth = ImageMessages.dp(b.root.context, 220)
                HtmlPreview.bind(b.codeContainer, rich.blocks, blockWidth, onOpenBlock)
            }

            // 文字气泡自己也要接长按：只靠 bubbleContainer 时，TextView 可能先消费事件，
            // 点在正文上不弹菜单。把被长按的 View 一起传出去，菜单才能贴着气泡弹。
            // 图片 / 文件另有各自回调，不会重复触发；流式临时消息（id = -1）不参与操作。
            // 多选模式下长按等同于点一下：勾上 / 取消，不弹菜单。
            val longPressBubble = { anchor: View ->
                if (msg.id > 0) {
                    if (selectMode) onToggleSelect?.invoke(msg) else onLongPress(msg, anchor)
                }
                true
            }
            b.bubble.setOnLongClickListener { longPressBubble(if (hasText) b.bubble else b.bubbleContainer) }
            b.bubbleContainer.setOnLongClickListener { longPressBubble(b.bubbleContainer) }
        }

        /** 转发消息独占一行：隐藏普通气泡 / 附件，只画卡片 + 我的头像。 */
        private fun bindForward(
            msg: MessageEntity,
            snapshot: ForwardSnapshot,
            previousAt: Long?,
            onOpenForward: (String) -> Unit,
        ) {
            val showTime = ChatTimeLabels.startsGroup(previousAt, msg.createdAt)
            b.timeHeader.isVisible = showTime
            if (showTime) b.timeHeader.text = ChatTimeLabels.label(msg.createdAt)

            b.bubble.isVisible = false
            b.imageGrid.isVisible = false
            b.fileCards.isVisible = false
            b.codeContainer.isVisible = false
            b.affinityHint.isVisible = false
            b.moodHint.isVisible = false
            b.silenceText.isVisible = false
            b.toolCallChip.isVisible = false
            b.readReceipt.isVisible = false
            b.quoteBlock.isVisible = false
            b.avatarAi.isVisible = false
            b.avatarUser.isVisible = true
            UserAvatarStore.bind(b.avatarUser, b.root.context)

            b.messageRow.gravity = Gravity.END
            b.bubbleContainer.gravity = Gravity.END
            b.messageRow.updatePadding(left = 0)

            val selectable = selectMode && msg.id > 0
            b.selectionCheck.isVisible = selectable
            if (selectable) {
                val checked = msg.id in selectedIds
                b.selectionBox.setBackgroundResource(
                    if (checked) R.drawable.bg_check_circle_on else R.drawable.bg_check_circle_off,
                )
                b.selectionTick.isVisible = checked
            }
            b.messageRow.updatePadding(left = ImageMessages.dp(b.root.context, if (selectMode) 40 else 0))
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

    /** 引用块抬头：「发送者 HH:mm」。时间没了就只显示发送者。 */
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

    /**
     * 引用标题栏相关处理。
     *
     * @param msg 消息
     * @return String 类型结果
     */
    private fun quoteHeader(msg: MessageEntity): String {
        val time = if (msg.quoteTime > 0) {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(msg.quoteTime))
        } else {
            ""
        }
        return listOf(msg.quoteSender, time).filter { it.isNotBlank() }.joinToString(" ")
    }

    private companion object {
        const val PAYLOAD_AVATAR = "avatar"

        val DIFF = object : DiffUtil.ItemCallback<MessageEntity>() {
            /**
             * 判断两个条目是否为同一实体。
             * DiffUtil 用它决定移动还是刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
            override fun areItemsTheSame(oldItem: MessageEntity, newItem: MessageEntity) =
                oldItem.id == newItem.id && oldItem.role == newItem.role

            /**
             * 判断同一实体的内容是否变化。
             * DiffUtil 用它决定是否触发局部刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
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
