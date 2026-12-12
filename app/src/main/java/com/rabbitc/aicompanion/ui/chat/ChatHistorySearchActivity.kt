package com.rabbitc.aicompanion.ui.chat

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.tabs.TabLayout
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.RecentMessageCache
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityChatHistoryBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 查找聊天记录（QQ「分类查找」同款口径）。
 *
 * - **聊天记录**：顶部搜索框按内容过滤，结果直接复用聊天气泡样式（含时间分隔、图片、文件卡片），
 *   但只出现在这一页，不回到聊天主界面；
 * - **图片 / 文件**：按日期分组，像 QQ 一样只看媒体；
 * - 日期对所有页签生效，可随时清除。
 *
 * 数据一次读进内存：一段会话的消息量通常不大，换页签 / 改关键词时不用反复查库。
 */
class ChatHistorySearchActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatHistoryBinding
    private lateinit var db: AppDatabase

    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }

    private val messageAdapter = MessageAdapter(
        // 搜索结果页只读，长按不弹操作菜单
        onLongPress = { _, _ -> },
        onOpenImage = { path -> ImagePreviewDialog.show(this@ChatHistorySearchActivity, path) },
        onOpenFile = { path -> showFileHint(path) },
        onOpenBlock = { block -> HtmlPreview.showFullScreen(this@ChatHistorySearchActivity, block) },
    )

    private val mediaAdapter = HistoryMediaAdapter(
        onOpenImage = { path -> ImagePreviewDialog.show(this@ChatHistorySearchActivity, path) },
        onOpenFile = { path -> showFileHint(path) },
        onOpenBlock = { block -> HtmlPreview.showFullScreen(this@ChatHistorySearchActivity, block) },
    )

    private var messages: List<MessageEntity> = emptyList()
    private var attachmentMap: Map<Long, AttachmentEntity> = emptyMap()
    private var companion: CompanionEntity? = null

    private var tab = TAB_CHAT
    private var query = ""
    private var selectedDate: LocalDate? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityChatHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.headTitle.text = "查找聊天记录"
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = messageAdapter

        listOf("聊天记录", "图片", "文件").forEach { binding.tabs.addTab(binding.tabs.newTab().setText(it)) }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                tab = t.position
                render()
            }

            override fun onTabUnselected(t: TabLayout.Tab) = Unit
            override fun onTabReselected(t: TabLayout.Tab) = Unit
        })

        binding.searchInput.doAfterTextChanged { editable ->
            query = editable?.toString().orEmpty()
            render()
        }
        binding.btnDate.setOnClickListener { showDatePicker() }
        binding.btnClearDate.setOnClickListener {
            selectedDate = null
            render()
        }

        load()
    }

    private fun load() {
        lifecycleScope.launch {
            // 首帧加速：先用启动缓存的最近 40 条渲染，随后全量查库覆盖。
            // 缓存只读、不参与写入，故不会出现已删消息（真值永远来自下面的全量查询）。
            RecentMessageCache.seed(conversationId)?.let { seeded ->
                messages = seeded
                render()
            }
            val snapshot = withContext(Dispatchers.IO) {
                val conversation = db.conversationDao().getById(conversationId)
                val isGroup = conversation?.type == ConversationEntity.TYPE_GROUP
                val memberAvatars = if (isGroup) {
                    db.groupMemberDao().getByConversation(conversationId).mapNotNull { member ->
                        db.companionDao().getById(member.companionId)?.let { it.id to it.avatarUri }
                    }.toMap()
                } else emptyMap()
                Snapshot(
                    messages = db.messageDao().getByConversation(conversationId),
                    attachments = db.attachmentDao().getAll(),
                    companion = if (companionId > 0L) db.companionDao().getById(companionId) else null,
                    memberAvatars = memberAvatars,
                )
            }
            messages = snapshot.messages
            attachmentMap = snapshot.attachments.associateBy { it.id }
            companion = snapshot.companion
            messageAdapter.companionId = companionId
            messageAdapter.companionAvatarRef = companion?.avatarUri
            messageAdapter.senderAvatarRefs = snapshot.memberAvatars
            messageAdapter.attachmentPaths = attachmentMap.mapValues { it.value.localPath }
            render()
        }
    }

    private fun render() {
        binding.searchInput.isVisible = tab == TAB_CHAT
        binding.btnDate.text = selectedDate?.toString() ?: "全部日期"
        binding.btnClearDate.isVisible = selectedDate != null

        when (tab) {
            TAB_IMAGE -> renderMedia(images = true)
            TAB_FILE -> renderMedia(images = false)
            else -> renderChat()
        }
    }

    private fun renderChat() {
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = messageAdapter

        val keyword = query.trim()
        val shown = messages
            .filter { it.role != "system" && dateMatches(it) }
            .filter { keyword.isBlank() || displayText(it).contains(keyword, ignoreCase = true) }
        messageAdapter.submitList(shown)

        showEmpty(
            shown.isEmpty(),
            if (keyword.isBlank() && selectedDate == null) {
                "这段聊天还没有记录。"
            } else {
                "没有找到匹配的聊天记录。"
            },
        )
    }

    private fun renderMedia(images: Boolean) {
        val items = ArrayList<HistoryItem>()
        var lastDay: LocalDate? = null
        messages
            .filter { it.role != "system" && dateMatches(it) }
            // 图片 / 文件按日期倒序：最新的一天、最新的一条排在最前
            .sortedWith(compareByDescending<MessageEntity> { it.createdAt }.thenByDescending { it.id })
            .forEach { message ->
                val attachments = attachmentPathsOf(message)
                val selected = if (images) {
                    attachments.filter { FileCards.isImage(it) }
                } else {
                    attachments.filterNot { FileCards.isImage(it) }
                }
                // 图片页签还要收 AI 画图：SVG / HTML 存在正文围栏里，用聊天页同一套解析
                val blocks = if (images && message.role == "assistant") {
                    RichContent.parse(message.content).blocks
                } else {
                    emptyList()
                }
                if (selected.isEmpty() && blocks.isEmpty()) return@forEach
                val day = HistoryDates.day(message.createdAt)
                if (day != lastDay) {
                    items += HistoryItem.Day(HistoryDates.label(day))
                    lastDay = day
                }
                blocks.forEach { block ->
                    val kind = if (block.lang == "html" || block.lang == "htm") "网页卡片" else "SVG"
                    items += HistoryItem.AiImage(
                        block = block,
                        messageId = message.id,
                        meta = "AI 画图（$kind） · ${senderName(message)} · " +
                            HistoryDates.time(message.createdAt),
                    )
                }
                selected.forEach { path ->
                    if (images) {
                        items += HistoryItem.Image(path)
                    } else {
                        items += HistoryItem.File(path, fileMeta(message, path))
                    }
                }
            }

        binding.list.layoutManager = if (images) {
            GridLayoutManager(this, 3).also { grid ->
                grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int =
                        if (mediaAdapter.itemAt(position) is HistoryItem.Image) 1 else 3
                }
            }
        } else {
            LinearLayoutManager(this)
        }
        binding.list.adapter = mediaAdapter
        mediaAdapter.submitList(items)
        showEmpty(
            items.isEmpty(),
            when {
                images && selectedDate != null -> "这一天没有图片。"
                images -> "这段聊天还没有图片。"
                selectedDate != null -> "这一天没有文件。"
                else -> "这段聊天还没有文件。"
            },
        )
    }

    private fun dateMatches(message: MessageEntity): Boolean =
        selectedDate == null || HistoryDates.day(message.createdAt) == selectedDate

    /** 搜索只搜正文：关系 / 情绪哨兵和画图源码不该被用户当成聊天内容搜到。 */
    private fun displayText(message: MessageEntity): String =
        RelationDirective.parseAndStrip(message.content).first

    private fun attachmentPathsOf(message: MessageEntity): List<String> =
        message.attachmentIds.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .mapNotNull { attachmentMap[it]?.localPath }
            .filter { it.isNotBlank() }

    private fun fileMeta(message: MessageEntity, path: String): String {
        val size = attachmentMap.values.firstOrNull { it.localPath == path }?.sizeBytes ?: 0L
        return listOfNotNull(
            if (size > 0L) FileCards.formatSize(size) else null,
            senderName(message),
            HistoryDates.time(message.createdAt),
        ).joinToString(" · ")
    }

    private fun senderName(message: MessageEntity): String = when {
        message.role == "user" -> "我"
        message.senderName.isNotBlank() -> message.senderName
        companion != null -> companion!!.name
        else -> "AI"
    }

    private fun showEmpty(empty: Boolean, text: String) {
        binding.emptyHint.isVisible = empty
        binding.emptyHint.text = text
    }

    private fun showDatePicker() {
        val initial = selectedDate ?: LocalDate.now()
        DatePickerDialog(
            this,
            { _, year, month, day ->
                selectedDate = LocalDate.of(year, month + 1, day)
                render()
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth,
        ).show()
    }

    private fun showFileHint(path: String) {
        startActivity(FilePreviewActivity.intent(this, path))
    }

    override fun onDestroy() {
        binding.list.adapter = null
        super.onDestroy()
    }

    private class Snapshot(
        val messages: List<MessageEntity>,
        val attachments: List<AttachmentEntity>,
        val companion: CompanionEntity?,
        /** 群聊成员 id → 头像引用；单聊为空，让适配器走原来的单头像逻辑。 */
        val memberAvatars: Map<Long, String?>,
    )

    companion object {
        private const val EXTRA_CONVERSATION_ID = "conversationId"
        private const val EXTRA_COMPANION_ID = "companionId"
        private const val TAB_CHAT = 0
        private const val TAB_IMAGE = 1
        private const val TAB_FILE = 2

        fun intent(context: Context, conversationId: Long, companionId: Long): Intent =
            Intent(context, ChatHistorySearchActivity::class.java)
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)
                .putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
