package com.rabbitc.aicompanion.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Toast
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.core.group.GroupBudget
import com.rabbitc.aicompanion.MainActivity
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AppSettingsEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.databinding.ActivityChatBinding
import com.rabbitc.aicompanion.databinding.DialogConversationsBinding
import com.rabbitc.aicompanion.databinding.ItemConversationBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.group.GroupEditActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 单聊页（独立 Activity，参考 QQ 单聊）。
 *
 * 布局见 `res/layout/activity_chat.xml`：标题栏（头像 / 名字 / 关系阶段 / 换背景）
 * + 消息区（背景可切换）+ 输入区（输入框 / 发送 / 停止 / 底部工具条）。
 */
class ChatActivity : AppCompatActivity() {

    /** 群聊预算提示是否已经问过（勾了「不再提示」就不再打扰）。 */
    private val budgetAskedKey = "group_budget_asked"

    private lateinit var binding: ActivityChatBinding
    private lateinit var db: AppDatabase

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    private val groupConversationId: Long by lazy { intent.getLongExtra(EXTRA_GROUP_CONVERSATION_ID, 0L) }

    /** 群聊（AGENTS.md §11）：走独立的 ViewModel，不复用刚聊那套「一问一答」的状态。 */
    private val isGroup: Boolean get() = groupConversationId > 0

    private val vm: ChatViewModel by lazy {
        ViewModelProvider(
            this,
            ChatViewModel.factory(this, companionId, conversationId),
        )[ChatViewModel::class.java]
    }

    private val groupVm: GroupChatViewModel by lazy {
        ViewModelProvider(
            this,
            GroupChatViewModel.factory(this, groupConversationId),
        )[GroupChatViewModel::class.java]
    }

    private val adapter = MessageAdapter(
        onLongPress = { showMessageActions(it) },
        onOpenImage = { path -> ImagePreviewDialog.show(this, path) },
        onOpenBlock = { block -> HtmlPreview.showFullScreen(this, block) },
    )

    private val groupAdapter by lazy {
        GroupChatAdapter(
            companionAvatars = { groupAvatars },
            onLongPress = { showGroupMessageActions(it) },
            onOpenImage = { path -> ImagePreviewDialog.show(this, path) },
            onOpenBlock = { block -> HtmlPreview.showFullScreen(this, block) },
        )
    }

    /** 群成员 id → (companionId, 头像引用)。 */
    private var groupAvatars: Map<Long, Pair<Long, String?>> = emptyMap()
    private var groupMembers: List<Pair<Long, String>> = emptyList()

    /** 群成员 id（按 group_members 顺序），用来在 companions 晚到时重算 [groupMembers]。 */
    private var groupMemberRows: List<Long> = emptyList()

    private var messages: List<MessageEntity> = emptyList()
    private var generation = ChatViewModel.GenerationState()
    private var groupState = GroupChatViewModel.State()
    private var active: CompanionEntity? = null
    private var companions: List<CompanionEntity> = emptyList()
    private var conversations: List<ConversationEntity> = emptyList()

    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        // 群聊和单聊共用这个选择器，但落库走各自的路：群聊不进「待发附件」栏，选完立刻发出去
        if (isGroup) {
            lifecycleScope.launch {
                val id = groupVm.addImage(this@ChatActivity, uri)
                if (id > 0L) {
                // 发图同样会触发一轮，先问预算
                sendGroupWithBudgetNotice(binding.inputBox.text.toString(), listOf(id))
            }
                else Toast.makeText(this@ChatActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        } else {
            vm.addImageAttachment(this, uri)
        }
    }

    /** 选一张图当聊天背景。 */
    private val bgPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { saveCustomBackground(uri) }
            if (saved) {
                applyBackground(CUSTOM_INDEX)
                persistBackground(CUSTOM_INDEX)
            } else {
                Toast.makeText(this@ChatActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        // 副标题显示「关系类型 · 档位 好感度」，点一下进关系页看曲线。
        // 群聊不接（群没有关系档案），toast 提示一下，免得用户以为点了没反应。
        binding.subtitle.setOnClickListener {
            val id = companionId
            if (intent.getBooleanExtra(EXTRA_IS_GROUP, false) || id <= 0) {
                android.widget.Toast.makeText(this, "群聊没有关系档案", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                startActivity(com.rabbitc.aicompanion.ui.relation.RelationActivity.intent(this, id))
            }
        }
        // 底部同时避让导航栏与输入法：键盘弹起时输入框贴在键盘上
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        binding.messageList.layoutManager = LinearLayoutManager(this)
        binding.messageList.adapter = if (isGroup) groupAdapter else adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSend.setOnClickListener {
            val text = binding.inputBox.text.toString()
            if (isGroup) {
                sendGroupWithBudgetNotice(text)
            } else {
                vm.send(text)
            }
            binding.inputBox.setText("")
        }
        binding.btnStop.setOnClickListener { if (isGroup) groupVm.stop() else vm.stop() }
        binding.btnErrorClose.setOnClickListener { vm.clearError() }
        binding.btnRetry.setOnClickListener { vm.retryLast() }
        binding.btnPickImage.setOnClickListener { sendOrPickImage() }
        binding.btnEmoji.setOnClickListener { showEmojiPicker() }
        binding.btnSessions.setOnClickListener { showConversations() }
        binding.btnMemory.setOnClickListener { openMain(R.id.memoryFragment) }
        binding.btnSoul.setOnClickListener { openMain(R.id.soulFragment) }
        binding.btnRelation.setOnClickListener { openRelation() }
        // 点头像也能进关系页（用户要求的第二个入口）
        binding.avatar.setOnClickListener { openRelation() }
        binding.btnBackground.setOnClickListener { showBackgroundPicker() }
        binding.btnGroupSettings.setOnClickListener { showGroupMenu() }
        binding.btnClearAttachment.setOnClickListener {
            vm.pendingAttachments.value.forEach { vm.removePendingAttachment(it.attachmentId) }
        }
        binding.inputBox.doAfterTextChanged { text ->
            // 群聊里输入 @ 就弹成员选择器。不靠按键事件（不同输入法/剪贴板行为不一致）：
            // 每次文本变化都看「光标前是不是单独一个 @」，再用标记位保证一次 @ 只弹一次。
            if (isGroup) {
                val value = text?.toString().orEmpty()
                val cursor = binding.inputBox.selectionStart.coerceIn(0, value.length)
                val atJustTyped = cursor > 0 && value[cursor - 1] == '@' &&
                    (cursor < 2 || value[cursor - 2].isWhitespace())
                if (atJustTyped && !mentionShownForAt) {
                    mentionShownForAt = true
                    showMentionPicker()
                } else if (!atJustTyped) {
                    mentionShownForAt = false
                }
            }
            updateSendState()
        }

        if (isGroup) {
            binding.btnGroupSettings.isVisible = true
            binding.btnMemory.isVisible = false
            binding.btnSoul.isVisible = false
            binding.btnRelation.isVisible = false
            binding.btnRetry.isVisible = false
            binding.inputBox.hint = "在群里说点什么，@ 可以点名…"
            observeGroup()
        } else {
            observe()
        }
        loadBackground()
    }

    /**
     * 群聊 ⋮ 菜单：群设置（成员/轮数/话题）、角色扮演（世界观提示词）、群背景。
     * 三个都是「群」层面的东西，塞进一个菜单比在标题栏再排三个图标清爽。
     */
    private fun showGroupMenu() {
        val items = arrayOf("群设置（成员 / 轮数 / 话题）", "角色扮演（世界观设定）", "群聊背景")
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(currentGroupTitle())
            .setItems(items) { _, which ->
                when (which) {
                    0 -> startActivity(GroupEditActivity.intent(this, groupConversationId))
                    1 -> showGroupSettingEditor()
                    else -> showBackgroundPicker()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.companions.collect {
                        companions = it
                        renderHeader()
                    }
                }
                launch {
                    vm.activeCompanion.collect {
                        active = it
                        val id = it?.id ?: companionId
                        adapter.companionId = id
                        adapter.companionAvatarRef = it?.avatarUri
                        AvatarLoader.bind(binding.avatar, id, it?.avatarUri)
                        renderHeader()
                    }
                }
                launch {
                    vm.messages.collect {
                        messages = it
                        renderMessages()
                    }
                }
                launch { vm.conversations.collect { conversations = it } }
                launch {
                    vm.generation.collect {
                        generation = it
                        renderGeneration()
                        renderMessages()
                    }
                }
                launch {
                    // 消息里存的是附件 id，这里拿到 id → 路径映射后才能把图片真的画出来。
                    // 群聊和单聊共用同一张附件表，所以两个 adapter 都要喂。
                    vm.attachments.collect {
                        adapter.attachmentPaths = it
                        groupAdapter.attachmentPaths = it
                        if (isGroup) renderGroupMessages()
                    }
                }
                launch {
                    vm.pendingAttachments.collect {
                        binding.attachmentRow.isVisible = it.isNotEmpty()
                        binding.attachmentText.text = "已选 ${it.size} 张图片，将随下一条消息发送"
                        updateSendState()
                    }
                }
            }
        }
    }

    private fun renderHeader() {
        val c = active
        binding.title.text = c?.name ?: "聊天"
        binding.subtitle.text = when {
            c == null -> "还没有角色"
            else -> {
                // 显示「关系类型 · 档位 好感度」，点一下进关系页看曲线
                val p = com.rabbitc.aicompanion.core.relation.RelationCodec.read(c.personalityJson)
                val profile = if (c.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    p
                } else {
                    com.rabbitc.aicompanion.core.relation.RelationCodec
                        .legacyStageFrom(c.relationshipStage)
                }
                profile.summary()
            }
        }
        binding.emptyHint.isVisible = messages.isEmpty() && !generation.generating
    }

    private fun renderMessages() {
        val items = messages.toMutableList()
        if (generation.generating) {
            val text = generation.streamingText.ifBlank { if (generation.thinking) "…" else "…" }
            items += MessageEntity(id = -1, conversationId = 0, role = "assistant", content = text)
        }
        adapter.submitList(items) {
            if (items.isNotEmpty()) binding.messageList.scrollToPosition(items.size - 1)
        }
        binding.emptyHint.isVisible = items.isEmpty()
    }

    private fun renderGeneration() {
        binding.errorRow.isVisible = generation.error.isNotEmpty()
        binding.errorText.text = generation.error
        binding.generatingBar.isVisible = generation.generating
        binding.btnStop.isVisible = generation.generating
        binding.btnSend.isVisible = !generation.generating
        updateSendState()
    }

    /** 群聊：所有状态都来自 GroupChatViewModel；群设置改完回来在 onResume 里刷新标题。 */
    private fun observeGroup() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    groupVm.messages.collect {
                        messages = it
                        renderGroupMessages()
                    }
                }
                launch {
                    groupVm.allCompanions.collect { list ->
                        companions = list
                        // 角色表晚到也要重算成员名：否则曾经出现过「0 人」（见 rebindGroupMembers 注释）
                        rebindGroupMembers()
                    }
                }
                launch {
                    groupVm.members.collect { rows ->
                        groupMemberRows = rows.map { it.companionId }
                        rebindGroupMembers()
                    }
                }
                launch {
                    groupVm.state.collect {
                        groupState = it
                        renderGroupMessages()
                        renderGroupGeneration()
                    }
                }
                launch { groupVm.conversation.collect { renderGroupHeader() } }
                launch {
                    // 群聊里也会有图片消息：拿不到 id → 路径映射就画不出来（气泡是空的）。
                    // 群聊用 GroupChatViewModel，所以这里要单独订阅一次，不能只靠单聊的 observe()。
                    db.attachmentDao().observeAll().collect {
                        val paths = it.associate { a -> a.id to a.localPath }
                        groupAdapter.attachmentPaths = paths
                        adapter.attachmentPaths = paths
                        renderGroupMessages()
                    }
                }
            }
        }
    }

    /**
     * 把「群成员 id」和「角色表」合成 [groupMembers]。
     *
     * 这两个流是**独立异步**的：members 先到、companions 还没到的时候，
     * 如果只在 members 的回调里算，成员会被全部过滤掉 → 顶栏显示「0 人」、群头像也拼不出来。
     * 所以两边谁变了都调这里重算一次。
     */
    private fun rebindGroupMembers() {
        if (groupMemberRows.isEmpty()) {
            groupMembers = emptyList()
            groupAvatars = emptyMap()
            groupAdapter.notifyDataSetChanged()
            renderGroupHeader()
            return
        }
        // 角色表还没到：先不动（等 allCompanions 到达时会再调一次）
        if (companions.isEmpty()) return
        groupMembers = groupMemberRows.mapNotNull { id ->
            companions.firstOrNull { it.id == id }?.let { c -> c.id to c.name }
        }
        groupAvatars = groupMembers.associate { (id, _) ->
            val c = companions.firstOrNull { it.id == id }
            id to (id to c?.avatarUri)
        }
        groupAdapter.notifyDataSetChanged()
        renderGroupHeader()
    }

    private fun renderGroupHeader() {
        val conv = groupVm.conversation.value
        val count = groupMembers.size
        binding.title.text = conv?.title ?: "群聊"
        binding.subtitle.text = when {
            conv == null -> "群聊"
            // 「N 人」= N 个 AI + 我。只有 AI 一个是「1 人」很怪，用户会以为是漏了谁。
            conv.topic.isNotBlank() -> "${count + 1} 人 · ${conv.topic}"
            else -> "${count + 1} 人"
        }
        val path = conv?.avatarPath.orEmpty()
        val bitmap = if (path.isNotBlank()) ImageMessages.load(path, 128) else null
        val members = groupMembers.mapNotNull { (id, _) -> companions.firstOrNull { it.id == id } }
        when {
            bitmap != null -> binding.avatar.setImageBitmap(bitmap)
            members.isNotEmpty() -> binding.avatar.setImageBitmap(GroupAvatar.compose(this, members, 128))
        }
        binding.emptyHint.isVisible = messages.isEmpty() && !groupState.running
        binding.emptyHint.text = "在群里说一句，或者直接看他们聊"
    }

    private fun currentGroupTitle(): String = groupVm.conversation.value?.title ?: "群聊"

    /**
     * 角色扮演 / 世界观设定编辑器。
     *
     * 和「群话题」分工不同：话题是**这一轮聊什么**（一句话），世界观是**这是什么世界**
     * （场景、时间、规矩、称呼、禁忌），整段注入每位成员的 prompt，优先级高于性格标签。
     * 空着就是不启用——老群聊升级上来默认是空的，行为不变。
     */
    private fun showGroupSettingEditor() {
        val conv = groupVm.conversation.value
        val input = android.widget.EditText(this).apply {
            setText(conv?.setting.orEmpty())
            setHint(
                "例：这是一个周一的早上，大家刚在办公室打卡。\n" +
                    "称呼：彼此叫外号（阿砚叫「老砚」，老周叫「周哥」）。\n" +
                    "规矩：谁提「加班」就得自罚一句自嘲；话题不能离开办公室。",
            )
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            minLines = 6
            maxLines = 12
            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.qq_text))
            setHintTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.qq_muted))
            setBackgroundResource(R.drawable.bg_field)
            val pad = (12 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            textSize = 14f
        }
        val wrap = android.widget.FrameLayout(this).apply {
            val margin = (24 * resources.displayMetrics.density).toInt()
            setPadding(margin, margin, margin, 0)
            addView(
                input,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("角色扮演 · 世界观设定")
            .setMessage("写清楚这是个什么场景、大家怎么称呼、有什么规矩。留空则不启用。")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                val text = input.text?.toString().orEmpty().trim()
                groupVm.updateSetting(text)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private var lastGroupRenderSize = 0
    private var lastGroupRenderTail = 0L

    private fun renderGroupMessages() {
        val items = messages.toMutableList()
        if (groupState.streamingId != 0L) {
            // 正在流式的那条：id = -1 的临时消息，气泡显示已经解析出来的正文
            items += MessageEntity(
                id = -1,
                conversationId = groupConversationId,
                role = "assistant",
                content = groupState.streamingText.ifBlank { "…" },
                senderId = groupState.streamingId,
                senderName = groupState.streamingName,
            )
        }
        val tailId = items.lastOrNull()?.id ?: 0L
        // 只有「来了新消息」或「正在流式」才自动滚到底；单纯重绘保持用户当前位置
        val shouldStick = items.size > lastGroupRenderSize ||
            groupState.streamingId != 0L ||
            (tailId != lastGroupRenderTail && tailId > 0)
        lastGroupRenderSize = items.size
        lastGroupRenderTail = tailId
        groupAdapter.submitList(items) {
            if (items.isNotEmpty() && shouldStick) binding.messageList.scrollToPosition(items.size - 1)
        }
        binding.emptyHint.isVisible = items.isEmpty()
    }

    private fun renderGroupGeneration() {
        val s = groupState
        binding.errorRow.isVisible = s.error.isNotEmpty()
        binding.errorText.text = s.error
        binding.generatingBar.isVisible = s.running
        binding.btnStop.isVisible = s.running
        updateSendState()
        if (s.thinking.isNotEmpty() && s.streamingId == 0L) {
            binding.generatingBar.contentDescription =
                s.thinking.values.joinToString("、") { "$it 正在输入…" }
        }
    }

    private fun sendOrPickImage() {
        // 群聊也支持发图了：选完直接发出去，成员那边按「服务是否支持视觉」决定能看到图还是只能看到文字提示
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    /** @ 选择器：复用表情面板的「一行 3 个居中」做法。 */
    private fun showMentionPicker() {
        if (groupMembers.isEmpty()) return
        val density = resources.displayMetrics.density
        val cellW = (100 * density).toInt()
        val cellH = (44 * density).toInt()
        val gap = (3 * density).toInt()

        fun newCell(id: Long?, name: String): android.widget.TextView =
            android.widget.TextView(this).apply {
                text = "@$name"
                textSize = 14f
                gravity = android.view.Gravity.CENTER
                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.qq_blue_dark))
                setBackgroundResource(R.drawable.bg_icon_ripple)
                layoutParams = android.widget.LinearLayout.LayoutParams(cellW, cellH).apply {
                    marginStart = gap
                    marginEnd = gap
                }
                setOnClickListener {
                    if (id != null) insertMention(name)
                    dialogRef?.dismiss()
                }
            }

        val column = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(0, gap, 0, gap)
        }
        groupMembers.chunked(MENTION_PER_ROW).forEach { chunk ->
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
            }
            chunk.forEach { (id, name) -> row.addView(newCell(id, name)) }
            repeat(MENTION_PER_ROW - chunk.size) { row.addView(newCell(null, "").apply { alpha = 0f }) }
            column.addView(row)
        }
        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("点谁")
            .setView(column)
            .setNegativeButton("关闭", null)
            .create()
        dialogRef = dialog
        dialog.show()
    }

    private var dialogRef: androidx.appcompat.app.AlertDialog? = null

    /** 这次单独的 `@` 是否已经弹过面板（防每次文本变化重复弹）。 */
    private var mentionShownForAt = false

    /** 把输入框末尾那个 `@` 换成 `@名字 `。 */
    private fun insertMention(name: String) {
        val box = binding.inputBox
        val text = box.text.toString()
        if (!text.endsWith("@")) return
        box.setText(text.dropLast(1) + "@$name ")
        box.setSelection(box.text.length)
    }

    /** 群聊长按菜单：收藏 / 复制 / 删除（不做「重新生成」——群里那条是这个人当时说的，重生成别人也听不到）。 */
    private fun showGroupMessageActions(msg: MessageEntity) {
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        if (msg.role != "system") {
            labels += if (msg.favorite) "取消收藏" else "收藏"
            actions += {
                lifecycleScope.launch { groupVm.setFavorite(msg, !msg.favorite) }
            }
            labels += "复制"
            actions += {
                getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("message", msg.content))
            }
        }
        labels += "删除这条消息"
        actions += { lifecycleScope.launch { groupVm.deleteMessage(msg.id) } }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("消息操作")
            .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun updateSendState() {
        // 群聊里「有人在说」时仍然允许发送：那是在插话（发送会先叫停当前这一轮再重开）
        val canSend = (binding.inputBox.text.isNotBlank() || (!isGroup && vm.pendingAttachments.value.isNotEmpty())) &&
            (if (isGroup) true else !generation.generating)
        binding.btnSend.isEnabled = canSend
        binding.btnSend.alpha = if (canSend) 1f else 0.35f
    }

    // ---------- 聊天背景 ----------

    /** 群聊和单聊各自记一份背景：有人希望群里安静、私聊热闹。 */
    private val backgroundKey: String get() = if (isGroup) KEY_BG_GROUP else KEY_BG

    private fun loadBackground() {
        lifecycleScope.launch {
            val saved = db.appSettingsDao().get(backgroundKey)?.value?.toIntOrNull() ?: 0
            applyBackground(saved)
        }
    }

    private fun persistBackground(index: Int) {
        lifecycleScope.launch {
            db.appSettingsDao().put(AppSettingsEntity(backgroundKey, index.toString()))
        }
    }

    private fun applyBackground(index: Int) {
        if (index == CUSTOM_INDEX) {
            val bitmap = loadCustomBackground()
            if (bitmap != null) {
                binding.chatArea.background = BitmapDrawable(resources, bitmap).apply {
                    gravity = Gravity.FILL
                }
                return
            }
        }
        val res = BACKGROUNDS.getOrElse(index) { BACKGROUNDS[0] }
        runCatching { binding.chatArea.setBackgroundResource(res) }
    }

    private fun showBackgroundPicker() {
        val names = arrayOf(
            "默认（浅灰）", "蓝色渐变", "粉色渐变", "绿色渐变", "紫色渐变", "从相册选一张…",
        )
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(if (isGroup) "群聊背景" else "聊天背景")
            .setItems(names) { _, which ->
                if (which == CUSTOM_INDEX) {
                    bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } else {
                    applyBackground(which)
                    persistBackground(which)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun backgroundFile(): File =
        File(File(filesDir, "backgrounds"), "chat_bg.jpg")

    /** 自定义背景：按屏幕宽度降采样后存成 jpg，避免把几 MB 原图塞进内存。 */
    private fun saveCustomBackground(uri: android.net.Uri): Boolean = runCatching {
        val maxWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1080)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return false

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return false

        val dest = backgroundFile()
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bitmap.recycle()
        true
    }.getOrDefault(false)

    private fun loadCustomBackground(): Bitmap? {
        val file = backgroundFile()
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    // ---------- 表情 ----------

    /** 表情面板：一行 6 个，整体居中；点一下插入到光标位置。 */
    private fun showEmojiPicker() {
        val emojis = arrayOf(
            "😊", "🥰", "😘", "😳", "😭", "😴", "😤", "🤔",
            "😂", "🙈", "🤗", "😏", "😌", "🥺", "😅", "😇",
            "💗", "💔", "❤️", "🔥", "✨", "🌙", "🌸", "🍰",
            "☕", "🎵", "🐱", "🌧️", "🎁", "👀", "👍", "🙏",
        )
        val density = resources.displayMetrics.density
        val cell = (44 * density).toInt()
        val gap = (3 * density).toInt()
        val cells = mutableListOf<android.widget.TextView>()

        fun newCell(emoji: String): android.widget.TextView =
            android.widget.TextView(this).apply {
                text = emoji
                textSize = 22f
                gravity = android.view.Gravity.CENTER
                layoutParams = android.widget.LinearLayout.LayoutParams(cell, cell).apply {
                    marginStart = gap
                    marginEnd = gap
                }
            }

        // 每行 6 个的横向容器，行内居中；最后一行用透明格子补齐，保持列对齐
        val column = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
        }
        emojis.toList().chunked(EMOJI_PER_ROW).forEach { chunk ->
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            chunk.forEach { emoji ->
                val cellView = newCell(emoji)
                cells += cellView
                row.addView(cellView)
            }
            repeat(EMOJI_PER_ROW - chunk.size) {
                row.addView(newCell("").apply { alpha = 0f })
            }
            column.addView(row)
        }

        val scroll = android.widget.ScrollView(this).apply {
            setPadding(0, gap, 0, gap)
            addView(
                column,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("插入表情")
            .setView(scroll)
            .setNegativeButton("关闭", null)
            .create()

        cells.forEach { view ->
            view.setOnClickListener {
                val box = binding.inputBox
                val at = box.selectionStart.coerceAtLeast(0)
                box.text.insert(at, view.text)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    // ---------- 会话管理 ----------

    private fun showConversations() {
        val dialogBinding = DialogConversationsBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("会话管理")
            .setView(dialogBinding.root)
            .setNegativeButton("关闭", null)
            .create()

        dialogBinding.btnNewConversation.setOnClickListener {
            vm.newConversation()
            dialog.dismiss()
        }
        dialogBinding.emptyHint.isVisible = conversations.isEmpty()
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        conversations.forEach { conv ->
            val row = ItemConversationBinding.inflate(layoutInflater, dialogBinding.conversationList, false)
            row.title.text = conv.title
            row.time.text = fmt.format(Date(conv.updatedAt))
            row.btnSwitch.setOnClickListener {
                vm.switchConversation(conv.id)
                dialog.dismiss()
            }
            row.btnDelete.setOnClickListener {
                vm.deleteConversation(conv.id)
                dialog.dismiss()
            }
            dialogBinding.conversationList.addView(row.root)
        }
        dialog.show()
    }

    // ---------- 消息操作 ----------

    private fun showMessageActions(msg: MessageEntity) {
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        labels += if (msg.favorite) "取消收藏" else "收藏"
        actions += { vm.toggleFavorite(msg) }

        labels += "复制"
        actions += {
            val text = com.rabbitc.aicompanion.core.relation.RelationDirective
                .parseAndStrip(msg.content).first
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("message", text))
        }

        if (msg.role == "assistant") {
            labels += "重新生成"
            actions += { vm.retryLast() }
        }
        if (msg.role == "user") {
            labels += "标记记忆"
            actions += { vm.markAsMemory(msg) }
        }

        labels += "删除这条消息"
        actions += { vm.deleteMessage(msg) }

        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("消息操作")
            .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
            .setNegativeButton("关闭", null)
            .show()
    }

    // ---------- 跳转主界面二级页 ----------

    /**
     * 打开关系页（曲线 / 改类型 / 手调好感度 / 锁定）。
     *
     * 两个入口：工具条的关系图标、聊天页顶栏的头像。
     * 群聊没有关系档案——那种情况下图标是隐藏的，头像是拼合图，点了给个提示而不是静默无反应。
     */
    /**
     * 群聊发送前的预算提示。
     *
     * 用户原话：「群聊的预算，要不然在此之前提示一下」。
     *
     * 为什么必须提示：**群聊发一句 ≠ 一次模型调用**。
     * 一次发言会开一整轮编排，最多调用 `成员数 × 3` 次模型
     * （3 人 = 9 次），每次平均 5 万 tokens。用户按私聊的直觉发一句，
     * 实际花的是私聊 9 句的钱——不说清楚很容易把额度跑掉。
     *
     * 两种时机提示：
     * 1. **首次发送**：让他知道这个机制，可以勾「不再提示」；
     * 2. **累计用量接近上限**：必须确认，防止连发把额度耗尽。
     */
    private fun sendGroupWithBudgetNotice(text: String, attachmentIds: List<Long> = emptyList()) {
        if (text.isBlank() && attachmentIds.isEmpty()) return
        val est = groupVm.estimate()
        val usage = groupVm.budget.value
        val prefs = getSharedPreferences("local_ui", MODE_PRIVATE)
        val asked = prefs.getBoolean(budgetAskedKey, false)

        // 累计用量快用完：每次都问，不给「不再提示」的选项
        val nearlyOut = usage.remaining <= est.effectiveCalls
        if (nearlyOut) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("本群额度快用完了")
                .setMessage(
                    "本群已用掉 ${usage.callsUsed} / ${usage.callLimit} 次模型调用" +
                        "（约 ¥${"%.2f".format(GroupBudget.estimateCost(usage.callsUsed))}）。\n\n" +
                        "再发这一条，预计还会调用 ${est.effectiveCalls} 次" +
                        "（约 ¥${"%.2f".format(est.estimatedCost)}）。\n\n" +
                        "要继续吗？",
                )
                .setPositiveButton("继续") { _, _ ->
                    groupVm.resetBudget()
                    groupVm.send(text, attachmentIds)
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }

        // 已经提示过就不再打扰
        if (asked) {
            groupVm.send(text, attachmentIds)
            return
        }

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("群聊会消耗多次调用")
            .setMessage(
                "群聊里发一句话，会触发所有成员依次发言，最多 ${est.effectiveCalls} 次模型调用\n" +
                    "（${est.memberCount} 位成员，每次约 5 万 tokens）。\n\n" +
                    "按当前用量估算，这一条约 ¥${"%.2f".format(est.estimatedCost)}，\n" +
                    "实际取决于成员数量和对话长度。\n\n" +
                    "可以在群设置里调低「轮数上限」来控制成本。",
            )
            .setPositiveButton("知道了，发送") { _, _ ->
                prefs.edit().putBoolean(budgetAskedKey, true).apply()
                groupVm.send(text, attachmentIds)
            }
            .setNegativeButton("取消", null)
            .setNeutralButton("不再提示") { _, _ ->
                prefs.edit().putBoolean(budgetAskedKey, true).apply()
                groupVm.send(text, attachmentIds)
            }
            .show()
    }

    private fun openRelation() {
        if (intent.getBooleanExtra(EXTRA_IS_GROUP, false) || companionId <= 0) {
            android.widget.Toast.makeText(this, "群聊没有关系档案", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(com.rabbitc.aicompanion.ui.relation.RelationActivity.intent(this, companionId))
    }

    private fun openMain(destinationId: Int) {
        startActivity(MainActivity.intentTo(this, destinationId))
    }

    override fun onDestroy() {
        binding.messageList.adapter = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
    private const val EXTRA_IS_GROUP = "isGroup"
        private const val EXTRA_CONVERSATION_ID = "conversationId"
        private const val EXTRA_GROUP_CONVERSATION_ID = "groupConversationId"
        private const val KEY_BG = "chat_bg"

    /** 群聊背景独立一份（用户可能想让群里安静、私聊热闹）。 */
    private const val KEY_BG_GROUP = "group_chat_bg"
        private const val CUSTOM_INDEX = 5
        private const val EMOJI_PER_ROW = 6
        private const val MENTION_PER_ROW = 3

        private val BACKGROUNDS = intArrayOf(
            R.color.qq_page_bg,
            R.drawable.bg_chat_1,
            R.drawable.bg_chat_2,
            R.drawable.bg_chat_3,
            R.drawable.bg_chat_4,
        )

        fun intent(context: Context, companionId: Long, conversationId: Long): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)

        /** 打开群聊：群会话走 groupConversationId，走 GroupChatViewModel。 */
        fun intentGroup(context: Context, groupConversationId: Long): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_GROUP_CONVERSATION_ID, groupConversationId)
    }
}
