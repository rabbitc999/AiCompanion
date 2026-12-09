package com.rabbitc.aicompanion.ui.chat

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.GroupListRow
import com.rabbitc.aicompanion.databinding.ItemChatListBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * 消息列表适配器：单聊 / 群聊 / 隐藏会话聚合入口。
 *
 * - 侧滑露出「置顶 / 隐藏会话」；
 * - 长按弹同一组菜单；
 * - 右侧红色角标显示未读数（打开会话时自动清零，没有手动「标为已读」）。
 */
class ConversationListAdapter(
    private val onOpenSingle: (com.rabbitc.aicompanion.core.data.db.ChatListRow) -> Unit,
    private val onOpenGroup: (GroupListRow) -> Unit,
    private val onOpenHidden: (ConversationRow.Hidden) -> Unit,
    private val onPin: (ConversationRow) -> Unit,
    private val onHide: (ConversationRow) -> Unit,
) : ListAdapter<ConversationRow, ConversationListAdapter.VH>(DIFF) {

    /** 草稿按会话 key 索引，由主页每次 render 前刷新进来。 */
    var drafts: Map<String, com.rabbitc.aicompanion.core.chat.ChatDrafts.Draft> = emptyMap()

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("MM-dd", Locale.getDefault())
    private val touchSlop = ViewConfiguration.getTouchSlop()

    /** 同一时刻只允许一行处于侧滑打开状态。 */
    private var openFront: View? = null

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemChatListBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    override fun onViewRecycled(holder: VH) {
        holder.resetSwipe()
        if (openFront === holder.front) openFront = null
        super.onViewRecycled(holder)
    }

    private fun closeOthers(except: View) {
        openFront?.takeIf { it !== except }?.animate()?.translationX(0f)?.setDuration(160)?.start()
        openFront = except
    }

    inner class VH(private val b: ItemChatListBinding) : RecyclerView.ViewHolder(b.root) {

        val front: View get() = b.front

        private var downX = 0f
        private var downY = 0f
        private var startX = 0f
        private var swiping = false
        private var actionsWidth = 0

        init {
            b.front.doOnLayout { actionsWidth = b.actions.width }

            b.front.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        startX = v.translationX
                        swiping = false
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (!swiping && abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                            swiping = true
                            v.parent.requestDisallowInterceptTouchEvent(true)
                        }
                        if (swiping) {
                            v.translationX = (startX + dx).coerceIn(-actionsWidth.toFloat(), 0f)
                            true
                        } else {
                            false
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (swiping) {
                            settle(v)
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }

            b.front.setOnLongClickListener {
                if (swiping) {
                    true
                } else {
                    val item = bindingAdapterPosition.takeIf { it >= 0 }?.let(::getItem)
                    if (item != null) showMenu(item)
                    true
                }
            }

            b.actionPin.setOnClickListener { act { onPin(it) } }
            b.actionHide.setOnClickListener { act { onHide(it) } }
        }

        fun bind(item: ConversationRow) {
            b.front.translationX = 0f
            when (item) {
                is ConversationRow.Single -> {
                    val row = item.row
                    AvatarLoader.bind(b.avatar, row.companionId, row.avatarRef)
                    b.name.text = row.companionName
                    bindPreview(
                        draftKey = com.rabbitc.aicompanion.core.chat.ChatDrafts.singleKey(row.companionId),
                        fallback = row.lastMessage
                            ?.let { RichContent.preview(it, 60) }
                            ?.takeIf { it.isNotBlank() }
                            ?: "还没有聊天，去打个招呼吧",
                    )
                    b.time.text = formatTime(row.updatedAt)
                    b.front.setOnClickListener { onOpenSingle(row) }
                }
                is ConversationRow.Group -> {
                    val row = item.row
                    val cached = ImageMessages.load(row.avatarPath, 100)
                    if (cached != null) {
                        b.avatar.setImageBitmap(cached)
                    } else {
                        b.avatar.setImageResource(
                            com.rabbitc.aicompanion.ui.avatar.AvatarPresets.at(row.conversationId.toInt()),
                        )
                    }
                    b.name.text = "${row.title}（${row.memberCount + 1}）"
                    val who = row.lastSenderName?.takeIf { it.isNotBlank() }
                    bindPreview(
                        draftKey = com.rabbitc.aicompanion.core.chat.ChatDrafts.groupKey(row.conversationId),
                        fallback = row.lastMessage
                            ?.let { RichContent.preview(it, if (who != null) 54 else 60) }
                            ?.let { if (who != null && it.isNotBlank()) "$who：$it" else it }
                            ?.takeIf { it.isNotBlank() }
                            ?: "群里还没人说话，进去起个头",
                    )
                    b.time.text = formatTime(row.updatedAt)
                    b.front.setOnClickListener { onOpenGroup(row) }
                }
                is ConversationRow.Hidden -> {
                    b.avatar.setImageResource(R.drawable.ic_hidden_session)
                    b.name.text = "隐藏会话"
                    b.preview.text = if (item.unreadCount > 0) {
                        "${item.sessions.size} 个会话有新消息"
                    } else {
                        "${item.sessions.size} 个会话已收起"
                    }
                    b.time.text = ""
                    b.front.setOnClickListener { onOpenHidden(item) }
                }
            }
            // 置顶行给一点浅灰底色，和普通会话区分开；隐藏会话聚合行保持白色。
            b.front.setBackgroundColor(
                b.root.context.getColor(if (item.pinned) R.color.qq_field else R.color.white),
            )
            b.actionPin.text = when (item) {
                is ConversationRow.Hidden -> "恢复"
                else -> if (item.pinned) "取消置顶" else "置顶"
            }
            b.actionHide.text = if (item is ConversationRow.Hidden) "全部恢复" else "隐藏会话"
            bindUnread(item.unreadCount)
        }

        fun resetSwipe() {
            swiping = false
            b.front.translationX = 0f
        }

        /** 有草稿时预览行显示橙色铅笔 + 草稿内容，盖掉最后一条消息；没有就恢复普通样式。 */
        private fun bindPreview(draftKey: String, fallback: String) {
            val draft = drafts[draftKey]
            if (draft != null && !draft.isEmpty) {
                b.preview.text = draft.preview
                b.preview.setCompoundDrawablesWithIntrinsicBounds(
                    androidx.core.content.ContextCompat.getDrawable(b.root.context, R.drawable.ic_draft),
                    null, null, null,
                )
                b.preview.compoundDrawablePadding = 4
            } else {
                b.preview.text = fallback
                b.preview.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null)
            }
        }

        private fun bindUnread(count: Int) {
            b.unreadBadge.isVisible = count > 0
            if (count > 0) b.unreadBadge.text = if (count > 99) "99+" else count.toString()
        }

        private fun settle(v: View) {
            val open = v.translationX < -actionsWidth * 0.45f
            v.animate()
                .translationX(if (open) -actionsWidth.toFloat() else 0f)
                .setDuration(160)
                .start()
            if (open) closeOthers(v) else if (openFront === v) openFront = null
        }

        private fun act(action: (ConversationRow) -> Unit) {
            val item = bindingAdapterPosition.takeIf { it >= 0 }?.let(::getItem) ?: return
            action(item)
            close(b.front)
        }

        private fun close(v: View) {
            v.animate().translationX(0f).setDuration(160).start()
            if (openFront === v) openFront = null
        }

        /** 长按弹 QQ 式深色横条菜单，锚在这一行上；不再用居中 Dialog 盖住整页。 */
        private fun showMenu(item: ConversationRow) {
            val pinLabel = if (item.pinned) "取消置顶" else "置顶"
            val menuItems = when (item) {
                is ConversationRow.Single, is ConversationRow.Group -> listOf(
                    ConversationActionPopup.Item(pinLabel) { onPin(item) },
                    ConversationActionPopup.Item("隐藏会话") { onHide(item) },
                )
                is ConversationRow.Hidden -> listOf(
                    ConversationActionPopup.Item("恢复全部会话") { onHide(item) },
                )
            }
            val activity = b.root.context as? android.app.Activity ?: return
            val list = b.root.parent as? RecyclerView ?: return
            ConversationActionPopup.show(activity, list, b.front, menuItems)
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
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<ConversationRow>() {
            override fun areItemsTheSame(oldItem: ConversationRow, newItem: ConversationRow): Boolean =
                when {
                    oldItem is ConversationRow.Single && newItem is ConversationRow.Single ->
                        oldItem.row.companionId == newItem.row.companionId
                    oldItem is ConversationRow.Group && newItem is ConversationRow.Group ->
                        oldItem.row.conversationId == newItem.row.conversationId
                    oldItem is ConversationRow.Hidden && newItem is ConversationRow.Hidden -> true
                    else -> false
                }

            override fun areContentsTheSame(oldItem: ConversationRow, newItem: ConversationRow): Boolean =
                oldItem == newItem
        }
    }
}
