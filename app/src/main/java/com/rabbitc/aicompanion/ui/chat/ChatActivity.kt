package com.rabbitc.aicompanion.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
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
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.core.data.db.QuoteSnapshot
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.core.location.LocationRepository
import com.rabbitc.aicompanion.core.weather.WeatherRepository
import com.rabbitc.aicompanion.core.permission.SystemPermissionRequester
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.voice.SpeechBaseline
import com.rabbitc.aicompanion.core.voice.SpeechOutput
import com.rabbitc.aicompanion.core.voice.SpeechText
import com.rabbitc.aicompanion.core.voice.SystemSpeechOutput
import com.rabbitc.aicompanion.core.voice.VoiceSettings
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.databinding.ActivityChatBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.group.GroupEditActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 单聊页（独立 Activity，参考 QQ 单聊）。
 *
 * 布局见 `res/layout/activity_chat.xml`：标题栏（头像 / 名字 / 关系阶段 / 聊天设置入口）
 * + 消息区（背景可切换）+ 输入区（输入框 / 发送 / 停止 / 底部工具条）。
 *
 * 背景、置顶、导出、删记录这些「设置」类操作都收在 [ChatSettingsActivity] 里，
 * 标题栏只留一个「≡」入口，不再按功能往右排图标。
 */
class ChatActivity : AppCompatActivity() {

    /** 群聊预算提示是否已经问过（勾了「不再提示」就不再打扰）。 */
    private val budgetAskedKey = "group_budget_asked"

    private lateinit var binding: ActivityChatBinding
    private lateinit var db: AppDatabase

    /** 普通聊天回复的朗读器；只有单聊、且标题栏声音图标打开时才用。 */
    private var chatSpeech: SpeechOutput? = null
    /** 播报基线：进聊天页不补读历史，打开播报也不补读，只读之后新到的回复（判定见 [SpeechBaseline]）。 */
    private val speechBaseline = SpeechBaseline()

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val groupConversationId: Long by lazy { intent.getLongExtra(EXTRA_GROUP_CONVERSATION_ID, 0L) }

    /** 群聊（AGENTS.md §11）：走独立的 ViewModel，不复用刚聊那套「一问一答」的状态。 */
    private val isGroup: Boolean get() = groupConversationId > 0

    private val vm: ChatViewModel by lazy {
        ViewModelProvider(
            this,
            ChatViewModel.factory(this, companionId),
        )[ChatViewModel::class.java]
    }

    private val groupVm: GroupChatViewModel by lazy {
        ViewModelProvider(
            this,
            GroupChatViewModel.factory(this, groupConversationId),
        )[GroupChatViewModel::class.java]
    }

    private val adapter = MessageAdapter(
        onLongPress = { msg, anchor -> showMessageActions(msg, anchor) },
        onOpenImage = { path -> ImagePreviewDialog.show(this, path) },
        onOpenFile = { path -> showFileHint(path) },
        onOpenBlock = { block -> HtmlPreview.showFullScreen(this, block) },
        onQuoteClick = { msg -> jumpToQuote(msg) },
    ).apply { onToggleSelect = { msg -> toggleSelect(msg) } }

    private val groupAdapter by lazy {
        GroupChatAdapter(
            companionAvatars = { groupAvatars },
            onLongPress = { msg, anchor -> showMessageActions(msg, anchor) },
            onOpenImage = { path -> ImagePreviewDialog.show(this, path) },
            onOpenFile = { path -> showFileHint(path) },
            onOpenBlock = { block -> HtmlPreview.showFullScreen(this, block) },
            onQuoteClick = { msg -> jumpToQuote(msg) },
        ).apply { onToggleSelect = { msg -> toggleSelect(msg) } }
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

    /** 待发送的引用：点「引用」时记下，发送成功 / 点关闭时清掉。 */
    private var pendingQuote: QuoteSnapshot? = null

    /** 多选模式：输入区换成操作栏，点消息勾选，底部批量复制 / 删除。 */
    private var selectMode = false
    private val selectedIds = linkedSetOf<Long>()

    /** 角色是否已经读到过一次：用来区分「还没加载」和「真的被删了」。 */
    private var companionLoaded = false

    /** 群会话是否已经读到过一次：用来区分「还没加载」和「群被解散了」。 */
    private var groupLoaded = false
    private var companions: List<CompanionEntity> = emptyList()

    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        // 群聊和单聊共用这个选择器，但落库走各自的路：群聊不进「待发附件」栏，选完立刻发出去
        if (isGroup) {
            lifecycleScope.launch {
                val id = groupVm.addImage(this@ChatActivity, uri)
                if (id > 0L) {
                // 发图同样会触发一轮，先问预算
                sendGroupWithBudgetNotice(binding.inputBox.text.toString(), listOf(id), pendingQuote)
            }
                else Toast.makeText(this@ChatActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        } else {
            vm.addImageAttachment(this, uri)
        }
    }

    /** 选文件（文档）发给角色：只在单聊可用，群聊只支持图片。 */
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        vm.addFileAttachment(this, uri)
    }

    /** 插件执行需要系统权限（如定位）时由这里弹出系统授权框。 */
    private val pluginPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            SystemPermissionRequester.onPermissionResult(lastRequestedPermission, granted)
        }
    private var lastRequestedPermission: String = android.Manifest.permission.ACCESS_FINE_LOCATION

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        SystemPermissionRequester.register { permission ->
            lastRequestedPermission = permission
            pluginPermissionLauncher.launch(permission)
        }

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

        binding.btnBack.setOnClickListener {
            if (selectMode) exitSelectMode() else goBack()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 多选时系统返回先退出多选，不要直接离开聊天页
                if (selectMode) exitSelectMode() else goBack()
            }
        })
        binding.btnSend.setOnClickListener {
            val rawText = binding.inputBox.text.toString()
            // 插件拦截在后台线程执行：Slash 命令 / 发送前改写都在这里完成。
            // 拦截失败时 process 返回原文，聊天主流程不受影响。
            lifecycleScope.launch {
                val effective = PluginSendGate.process(this@ChatActivity, rawText)
                if (effective == null) {
                    // 命令被插件消费或发送被取消：清输入框，但不落库、不请求模型
                    binding.inputBox.setText("")
                    return@launch
                }
                val quote = pendingQuote
                if (isGroup) {
                    sendGroupWithBudgetNotice(effective, quote = quote)
                } else {
                    // 空会话里发第一条：没有历史可以当基线，回过来这条要能读出来
                    if (messages.isEmpty()) speechBaseline.startFresh()
                    vm.send(effective, quote)
                }
                if (quote != null && !isGroup) clearQuote()
                binding.inputBox.setText("")
            }
        }
        binding.btnStop.setOnClickListener { if (isGroup) groupVm.stop() else vm.stop() }
        binding.btnErrorClose.setOnClickListener { vm.clearError() }
        binding.btnRetry.setOnClickListener { vm.retryLast() }
        binding.btnPickImage.setOnClickListener { sendOrPickImage() }
        binding.btnPickFile.setOnClickListener { pickFile() }
        binding.btnEmoji.setOnClickListener { showEmojiPicker() }
        binding.btnCancelQuote.setOnClickListener { clearQuote() }
        binding.btnExitSelect.setOnClickListener { exitSelectMode() }
        binding.btnSelectAll.setOnClickListener { selectAllMessages() }
        binding.btnCopySelected.setOnClickListener { copySelectedMessages() }
        binding.btnDeleteSelected.setOnClickListener { confirmDeleteSelected() }
        // 长期记忆 / 记忆画像 / 关系已经挪进聊天设置页的「关于 Ta」卡片，输入区只留说话相关的按钮
        // 点头像也能进关系页（保留这个快捷入口：想看看好感度时不用绕一圈设置）
        binding.avatar.setOnClickListener { openRelation() }
        binding.btnChatSettings.setOnClickListener { openChatSettings() }
        binding.btnVoice.setOnClickListener {
            val enabled = !VoiceSettings.isTtsEnabled(this)
            VoiceSettings.setTtsEnabled(this, enabled)
            renderVoiceIcon()
            if (!enabled) {
                chatSpeech?.stop()
                Toast.makeText(this, "已关闭语音播报", Toast.LENGTH_SHORT).show()
            } else {
                // 打开只负责打开开关：已有消息一律不补读，之后新到的回复才朗读（判定见 SpeechBaseline）。
                // 这样关掉再打开也不会把刚取消的那条重播一遍。
                Toast.makeText(this, "已开启语音播报", Toast.LENGTH_SHORT).show()
            }
        }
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
            // 单聊、群聊都用同一个「≡」进设置页：群聊原来那个 ⋮ 已经去掉，
            // 两套图标做同一件事只会让人以为点了会出不同的东西
            binding.btnRetry.isVisible = false
            binding.btnVoice.isVisible = false
            binding.inputBox.hint = "在群里说点什么，@ 可以点名…"
            observeGroup()
        } else {
            // 单聊才显示语音播报；默认关闭，点一下才开启
            binding.btnVoice.isVisible = true
            renderVoiceIcon()
            observe()
        }
        loadBackground()
    }

    override fun onResume() {
        super.onResume()
        if (isGroup) ConversationPresence.enterGroup(groupConversationId)
        else ConversationPresence.enterSingle(companionId)

        lifecycleScope.launch(Dispatchers.IO) {
            if (isGroup) db.conversationDao().clearUnread(groupConversationId)
            else db.companionDao().clearUnread(companionId)
        }
        // 沉默有 3–15 分钟上限：回到聊天页时重算一次，已读状态才会按时消失
        if (!isGroup) lifecycleScope.launch { vm.refreshMood() }
        // 聊天摘要：关着 app 期间如果攒够了轮数，回聊天页时补一次
        if (!isGroup) vm.maybeRollSummary()
        // 从聊天背景页选完回来，这里重读一次才生效（背景存在 app_settings 里）
        loadBackground()
        // 位置开启时每进一次聊天刷新一次；拿不到就继续用 24 小时内的缓存。
        // 天气用地是位置缓存里的城市中心，所以等定位刷新完再拉天气，避免拿旧城市查天气。
        if (!isGroup && LocationRepository.isEnabled(this)) {
            lifecycleScope.launch {
                LocationRepository.refresh(this@ChatActivity)
                if (WeatherRepository.isEnabled(this@ChatActivity)) {
                    WeatherRepository.refresh(this@ChatActivity)
                }
            }
        }
        // 群名 / 世界观 / 群头像可能在设置页或群设置里改过，回来同步一次标题栏
        if (isGroup) groupVm.reload()
    }

    override fun onPause() {
        chatSpeech?.stop()
        ConversationPresence.clear()
        super.onPause()
    }

    /**
     * 群聊 ⋮ 直接进聊天设置页（和单聊的「≡」是同一页），不再弹一层列表菜单。
     *
     * 群专属的「群设置 / 世界观」在那一页的第一张卡片里，通用项（置顶、背景、导出）
     * 在下面依次排开——点一次就到，少一层中转。
     */
    private fun openChatSettings() {
        startActivity(
            if (isGroup) {
                ChatSettingsActivity.intentGroup(this, groupConversationId)
            } else {
                ChatSettingsActivity.intentSingle(this, companionId)
            },
        )
    }

    private fun renderVoiceIcon() {
        val on = VoiceSettings.isTtsEnabled(this)
        binding.btnVoice.setImageResource(if (on) R.drawable.ic_volume_on else R.drawable.ic_volume_off)
        binding.btnVoice.alpha = if (on) 1f else 0.6f
    }

    /**
     * 播报固定走系统合成：不调用服务商语音接口，也不产生语音服务费。
     *
     * 引擎起不来（没设默认引擎 / 没装中文语音包）时弹一次 Toast 说明原因，
     * 否则用户点了声音图标只会得到一片安静。
     */
    private fun ensureChatSpeech(): SpeechOutput {
        chatSpeech?.let { return it }
        val output = SystemSpeechOutput(this) { reason -> showTtsUnavailable(reason) }
        chatSpeech = output
        return output
    }

    /**
     * 系统 TTS 起不来时的兜底。
     *
     * 常见于 `tts_default_synth` 为空（没设默认引擎）或没下载中文语音包：
     * 这时候只说「不可用」没用，得能把人送到系统设置里去选引擎 / 下语音包。
     */
    private fun showTtsUnavailable(reason: String) {
        // 放掉这个起不来的引擎，下次有新回复要念时重新绑定；
        // 否则 failed 会一直粘着，引擎修好了也永远没声。
        chatSpeech?.destroy()
        chatSpeech = null
        if (isFinishing || isDestroyed) return
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("语音播报打不开")
            .setMessage("$reason\n\n可以到系统设置里启用「文字转语音」引擎，并下载中文语音包，再回来试。")
            .setPositiveButton("去设置") { _, _ -> openTtsSettings() }
            .setNegativeButton("知道了", null)
            .show()
    }

    /** TTS 设置页没有公开常量，先试厂商 / 系统那个，失败再退到无障碍设置。 */
    private fun openTtsSettings() {
        val candidates = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
        Toast.makeText(this, "这台设备没有找到语音设置页", Toast.LENGTH_SHORT).show()
    }

    /**
     * 朗读一条 AI 回复。
     *
     * 打开播报时不会调用这里；只有 [SpeechBaseline.consume] 判定「这是新到的一条」时才播。
     */
    private fun speakReply(text: String) {
        if (!VoiceSettings.isTtsEnabled(this)) return
        // 正文里可能混着画图的 svg 源码（image 数组会被还原成 ```svg 围栏存进 content），
        // 直接念会把 <path d="..."> 一个字符一个字符读出来，所以先洗成纯文字。
        val plain = SpeechText.clean(text)
        if (plain.isBlank()) return
        lifecycleScope.launch {
            ensureChatSpeech().speak(plain.take(800)) {}
        }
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
                        // 角色在设置页被删掉了：这一页没有主人，自己关掉回消息列表，
                        // 否则会停在一个「查不到角色」的空聊天页上（发送必然失败）
                        if (it == null && companionLoaded) {
                            finish()
                            return@collect
                        }
                        if (it != null) companionLoaded = true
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
                        // 基线判定见 SpeechBaseline：空的首帧不能当基线，否则历史会被念出来
                        if (!isGroup) speechBaseline.consume(it)?.let { text -> speakReply(text) }
                        renderMessages()
                    }
                }
                launch {
                    vm.generation.collect {
                        generation = it
                        renderGeneration()
                        renderMessages()
                    }
                }
                launch {
                    vm.silenceActive.collect {
                        adapter.readReceiptVisible = it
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
                        val images = it.count { p -> !p.isFile }
                        // 页数分级（文档 §2.4）：超过上限只读前 10 页，这里直接告诉用户，
                        // 免得他以为整份都读完了
                        val files = it.filter { p -> p.isFile }.map { p ->
                            val doc = p.doc!!
                            val suffix = if (doc.remoteFileId.isNotBlank()) "（服务商解析）" else ""
                            if (doc.pages > com.rabbitc.aicompanion.core.files.PdfRasterizer.MAX_PAGES) {
                                "${doc.name}（共 ${doc.pages} 页，这次只读前 " +
                                    "${com.rabbitc.aicompanion.core.files.PdfRasterizer.MAX_PAGES} 页）"
                            } else {
                                doc.name + suffix
                            }
                        }
                        binding.attachmentText.text = when {
                            it.isEmpty() -> ""
                            files.isEmpty() -> "已选 $images 张图片，将随下一条消息发送"
                            images == 0 -> "将发送文件：${files.joinToString("、")}"
                            else -> "$images 张图片 + 文件 ${files.joinToString("、")}"
                        }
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
        // 沉默在 UI 上只表现为「已读」：占位消息连空行都不占，直接不进列表。
        val items = messages.filter {
            com.rabbitc.aicompanion.core.mood.MoodDirective.silenceNote(it.content) == null
        }.toMutableList()
        if (selectMode) retainSelection()
        // 流式临时气泡不再进列表：正文生成完后直接落库显示正式气泡，
        // 避免它和正式消息同时出现两条一模一样的内容。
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
                launch {
                    groupVm.conversation.collect {
                        // 群被解散了（例如在设置页点了「解散群聊」）：这一页没有内容了，自己关掉
                        if (it == null && groupLoaded) {
                            finish()
                            return@collect
                        }
                        if (it != null) groupLoaded = true
                        renderGroupHeader()
                    }
                }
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

    // 世界观编辑器已经搬到 ChatSettingsActivity（群聊 ⋮ → 设置页第一张卡片），
    // 那一页保存后回到这里，onResume 里的 groupVm.reload() 会把标题栏同步过来。

    private var lastGroupRenderSize = 0
    private var lastGroupRenderTail = 0L

    private fun renderGroupMessages() {
        val items = messages.toMutableList()
        if (selectMode) retainSelection()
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

    /**
     * 选文件发给角色。
     *
     * MIME 故意放开成任意类型：大量文件管理器把 .docx / .xlsx 报成 application/octet-stream，
     * 按 MIME 过滤会让用户在选文件时根本看不到自己的文档。支持与否改为**按后缀**在
     * [com.rabbitc.aicompanion.core.files.FileTextExtractor.isSupported] 里判断，选错了给提示。
     */
    private fun pickFile() {
        if (isGroup) {
            Toast.makeText(this, "群聊暂时只支持发图片", Toast.LENGTH_SHORT).show()
            return
        }
        filePicker.launch(arrayOf("*/*"))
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
                setTextColor(ThemeStyle.color(context, R.attr.mcAccentDeep))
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

    /** 群聊长按菜单已并入 [showMessageActions]：群聊只是少「重新生成 / 标记记忆」两项。 */
    private fun updateSendState() {
        // 群聊里「有人在说」时仍然允许发送：那是在插话（发送会先叫停当前这一轮再重开）
        val canSend = (binding.inputBox.text.isNotBlank() || (!isGroup && vm.pendingAttachments.value.isNotEmpty())) &&
            (if (isGroup) true else !generation.generating)
        binding.btnSend.isEnabled = canSend
        binding.btnSend.alpha = if (canSend) 1f else 0.35f
    }

    // ---------- 聊天背景 ----------

    /**
     * 背景的选择和自定义图都存在 `app_settings` / `files/backgrounds` 里，统一由
     * [ChatBackgrounds] 管；这里只负责「读出来刷到消息区」。
     *
     * 换背景的入口已经挪进聊天设置页，回来后 [onResume] 会再调一次本方法。
     */
    private fun loadBackground() {
        lifecycleScope.launch {
            val saved = db.appSettingsDao().get(ChatBackgrounds.key(isGroup))?.value?.toIntOrNull() ?: 0
            ChatBackgrounds.applyTo(this@ChatActivity, binding.chatArea, saved)
        }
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

    // ---------- 消息操作 ----------

    /**
     * 长按菜单：复制 / 引用 / 收藏 / 多选 /（重新生成）/（标记记忆）/ 删除。
     *
     * 群聊不出现「重新生成」「标记记忆」：群里那条是成员当时说的话，重生成别人也听不到；
     * 群聊也不抽长期记忆。system 提示只留删除。
     */
    private fun showMessageActions(msg: MessageEntity, anchor: View) {
        if (msg.id <= 0) return
        val items = mutableListOf<MessageActionPopup.Item>()
        val copyText = plainText(msg)
        val isSystem = msg.role == "system"

        if (!isSystem && copyText.isNotBlank()) {
            items += MessageActionPopup.Item("复制", R.drawable.ic_copy) { copyToClipboard(copyText) }
        }
        if (!isSystem) {
            items += MessageActionPopup.Item("引用", R.drawable.ic_quote) { startQuote(msg) }
            items += MessageActionPopup.Item("收藏", R.drawable.ic_heart) { favorite(msg) }
            items += MessageActionPopup.Item("多选", R.drawable.ic_multi_select) { enterSelectMode(msg.id) }
        }
        if (!isGroup && msg.role == "assistant") {
            items += MessageActionPopup.Item("重新生成", R.drawable.ic_retry) { vm.retryLast() }
        }
        if (!isGroup && msg.role == "user") {
            items += MessageActionPopup.Item("标记记忆", R.drawable.ic_memory) { vm.markAsMemory(msg) }
        }
        items += MessageActionPopup.Item("删除", R.drawable.ic_delete) {
            if (isGroup) lifecycleScope.launch { groupVm.deleteMessage(msg.id) } else vm.deleteMessage(msg)
        }
        MessageActionPopup.show(this, binding.messageList, anchor, items)
    }

    // ---------- 引用 ----------

    /** 点「引用」：输入框上方出现引用预览，发出去的消息会带上这份快照。 */
    private fun startQuote(msg: MessageEntity) {
        val content = displayText(msg)
        if (content.isBlank()) {
            Toast.makeText(this, "这条消息没有可以引用的文字", Toast.LENGTH_SHORT).show()
            return
        }
        val quote = QuoteSnapshot(
            messageId = msg.id,
            sender = senderLabel(msg),
            time = msg.createdAt,
            content = content.take(600),
        )
        pendingQuote = quote
        binding.quotePreview.isVisible = true
        binding.quotePreviewName.text = "引用 ${quote.sender}"
        binding.quotePreviewText.text = quote.content
        binding.inputBox.requestFocus()
    }

    private fun clearQuote() {
        pendingQuote = null
        binding.quotePreview.isVisible = false
        binding.quotePreviewName.text = ""
        binding.quotePreviewText.text = ""
    }

    /** 点引用块：滚到被引用的原消息；原消息已删就提示。 */
    private fun jumpToQuote(msg: MessageEntity) {
        val targetId = msg.quoteId
        if (targetId <= 0) return
        val list = if (isGroup) groupAdapter.currentList else adapter.currentList
        val index = list.indexOfFirst { it.id == targetId }
        if (index < 0) {
            Toast.makeText(this, "原消息已删除，引用内容只能在这里看", Toast.LENGTH_SHORT).show()
            return
        }
        (binding.messageList.layoutManager as? LinearLayoutManager)
            ?.scrollToPositionWithOffset(index, binding.messageList.height / 3)
    }

    /**
     * 消息展示 / 引用用的正文：剥掉关系、情绪哨兵和画图围栏；
     * 带图片或文件时把 `[图片]` / `[文件]` 一起带上——引用和收藏都要让 AI 与用户知道
     * 「这条里还有图 / 文件」，而不是只剩一行文字。
     */
    private fun displayText(msg: MessageEntity): String {
        val rich = RichContent.parse(
            com.rabbitc.aicompanion.core.relation.RelationDirective.parseAndStrip(msg.content).first,
        )
        val text = rich.text.trim()
        val paths = msg.attachmentIds.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .mapNotNull { attachmentPath(it) }
        // AI 画的图在 content 的代码围栏里；用户发的图 / 文件在附件表里
        val hasImage = rich.blocks.isNotEmpty() || paths.any { FileCards.isImage(it) }
        val hasFile = paths.any { !FileCards.isImage(it) }
        val marker = buildList {
            if (hasImage) add("[图片]")
            if (hasFile) add("[文件]")
        }.joinToString(" ")
        return when {
            text.isBlank() -> marker
            marker.isBlank() -> text
            else -> "$text $marker"
        }
    }

    /** 附件 id → 本地路径；单聊与群聊的映射挂在不同的地方。 */
    private fun attachmentPath(id: Long): String? =
        if (isGroup) groupAdapter.attachmentPaths[id] else vm.attachments.value[id]

    /** 只取真正可读的文字：用于「复制」——不把 [图片] 这种占位当内容。 */
    private fun plainText(msg: MessageEntity): String =
        RichContent.parse(
            com.rabbitc.aicompanion.core.relation.RelationDirective.parseAndStrip(msg.content).first,
        ).text.trim()

    /** 引用抬头 / 收藏夹里显示的发信人。 */
    private fun senderLabel(msg: MessageEntity): String = when {
        msg.role == "user" -> UserPrefs.nickname(this).ifBlank { "我" }
        isGroup -> msg.senderName.ifBlank { "群成员" }
        else -> active?.name ?: msg.senderName.ifBlank { "Ta" }
    }

    private fun copyToClipboard(text: String) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("message", text))
    }

    // ---------- 收藏 ----------

    private fun favorite(msg: MessageEntity) {
        val content = displayText(msg)
        if (content.isBlank()) {
            Toast.makeText(this, "这条消息没有可以收藏的内容", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            if (db.favoriteDao().countByMessage(msg.id) > 0) {
                Toast.makeText(this@ChatActivity, "已经收藏过了", Toast.LENGTH_SHORT).show()
                return@launch
            }
            db.favoriteDao().insert(
                FavoriteEntity(
                    messageId = msg.id,
                    conversationId = msg.conversationId,
                    role = msg.role,
                    senderName = senderLabel(msg),
                    content = content,
                    createdAt = msg.createdAt,
                ),
            )
            Toast.makeText(this@ChatActivity, "已收藏，可在消息页「收藏」里查看", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- 多选 ----------

    private fun enterSelectMode(initialId: Long) {
        if (selectMode) return
        selectMode = true
        selectedIds.clear()
        if (initialId > 0) selectedIds.add(initialId)
        // 输入区被操作栏顶掉，先把键盘收起来，免得它压着新出现的操作栏
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(binding.inputBox.windowToken, 0)
        binding.inputArea.isVisible = false
        binding.selectBar.isVisible = true
        adapter.setSelectMode(true)
        groupAdapter.setSelectMode(true)
        syncSelection()
    }

    private fun exitSelectMode() {
        if (!selectMode) return
        selectMode = false
        selectedIds.clear()
        binding.inputArea.isVisible = true
        binding.selectBar.isVisible = false
        adapter.setSelectMode(false)
        groupAdapter.setSelectMode(false)
        syncSelection()
    }

    private fun toggleSelect(msg: MessageEntity) {
        if (!selectMode || msg.id <= 0) return
        if (!selectedIds.remove(msg.id)) selectedIds.add(msg.id)
        syncSelection()
    }

    /** 消息刷新 / 删除后，丢掉已经不在会话里的勾选，避免批量操作打到看不见的消息。 */
    private fun retainSelection() {
        val valid = messages.map { it.id }.toSet()
        if (selectedIds.retainAll(valid)) syncSelection()
    }

    private fun syncSelection() {
        val ids = selectedIds.toSet()
        adapter.setSelectedIds(ids)
        groupAdapter.setSelectedIds(ids)
        if (!selectMode) return
        binding.selectInfo.text = "已选 ${ids.size} 项"
        val enabled = ids.isNotEmpty()
        listOf(binding.btnCopySelected, binding.btnDeleteSelected).forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.4f
        }
    }

    /** 全选当前会话里可以操作的消息；已经全选时再点一次取消。 */
    private fun selectAllMessages() {
        val all = messages.filter {
            it.id > 0 && it.role != "system" &&
                com.rabbitc.aicompanion.core.mood.MoodDirective.silenceNote(it.content) == null
        }.map { it.id }.toSet()
        if (selectedIds.containsAll(all)) {
            selectedIds.clear()
        } else {
            selectedIds.clear()
            selectedIds.addAll(all)
        }
        syncSelection()
    }

    private fun copySelectedMessages() {
        val picked = messages.filter {
            it.id in selectedIds && it.role != "system" &&
                com.rabbitc.aicompanion.core.mood.MoodDirective.silenceNote(it.content) == null
        }
        val texts = picked.map { plainText(it) }.filter { it.isNotBlank() }
        if (texts.isEmpty()) {
            Toast.makeText(this, "选中的消息没有文字可复制", Toast.LENGTH_SHORT).show()
            return
        }
        copyToClipboard(texts.joinToString("\n"))
        Toast.makeText(this, "已复制 ${texts.size} 条消息", Toast.LENGTH_SHORT).show()
        exitSelectMode()
    }

    private fun confirmDeleteSelected() {
        val ids = selectedIds.toList()
        if (ids.isEmpty()) {
            Toast.makeText(this, "先勾选消息", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除所选消息")
            .setMessage("将删除 ${ids.size} 条消息，无法恢复。")
            .setPositiveButton("删除") { _, _ ->
                if (isGroup) groupVm.deleteMessages(ids) else vm.deleteMessages(ids)
                exitSelectMode()
            }
            .setNegativeButton("取消", null)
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
    private fun sendGroupWithBudgetNotice(
        text: String,
        attachmentIds: List<Long> = emptyList(),
        quote: QuoteSnapshot? = null,
    ) {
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
                    sendGroupNow(text, attachmentIds, quote)
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }

        // 已经提示过就不再打扰
        if (asked) {
            sendGroupNow(text, attachmentIds, quote)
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
                sendGroupNow(text, attachmentIds, quote)
            }
            .setNegativeButton("取消", null)
            .setNeutralButton("不再提示") { _, _ ->
                prefs.edit().putBoolean(budgetAskedKey, true).apply()
                sendGroupNow(text, attachmentIds, quote)
            }
            .show()
    }

    /** 群聊真正发出去：一并清掉引用预览（取消预算提示时引用还留着）。 */
    private fun sendGroupNow(text: String, attachmentIds: List<Long>, quote: QuoteSnapshot?) {
        clearQuote()
        groupVm.send(text, attachmentIds, quote)
    }

    private fun openRelation() {
        if (intent.getBooleanExtra(EXTRA_IS_GROUP, false) || companionId <= 0) {
            android.widget.Toast.makeText(this, "群聊没有关系档案", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(com.rabbitc.aicompanion.ui.relation.RelationActivity.intent(this, companionId))
    }

    /** 点文件进独立预览页：图片/PDF 看画面，文档看抽取的文字，还能另存到本机。 */
    private fun showFileHint(path: String) {
        startActivity(FilePreviewActivity.intent(this, path))
    }

    override fun onDestroy() {
        SystemPermissionRequester.unregister()
        chatSpeech?.destroy()
        chatSpeech = null
        binding.messageList.adapter = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
    private const val EXTRA_IS_GROUP = "isGroup"
        private const val EXTRA_GROUP_CONVERSATION_ID = "groupConversationId"
        private const val EMOJI_PER_ROW = 6
        private const val MENTION_PER_ROW = 3

        /**
         * 打开单聊。
         *
         * 只传角色，不传会话：一个角色只有一段会话，会话由角色反查（见 [ChatViewModel]）。
         */
        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)

        /** 打开群聊：群会话走 groupConversationId，走 GroupChatViewModel。 */
        fun intentGroup(context: Context, groupConversationId: Long): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_GROUP_CONVERSATION_ID, groupConversationId)
    }

    /**
     * 聊天页返回上一页。
     * ...
     */
    private fun goBack() {
        if (isTaskRoot) {
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }
}
