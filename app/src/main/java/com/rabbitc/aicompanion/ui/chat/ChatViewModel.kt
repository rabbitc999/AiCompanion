package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.AiFailurePolicy
import com.rabbitc.aicompanion.core.ai.WebSearchTrigger
import com.rabbitc.aicompanion.core.permission.SystemPermissionRequester
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.summary.ChatSummarySettings
import com.rabbitc.aicompanion.core.summary.SingleChatSummarizer
import com.rabbitc.aicompanion.core.ai.DocumentUploader
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import com.rabbitc.aicompanion.core.data.MessagePaging
import com.rabbitc.aicompanion.core.data.RecentMessageCache
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.data.db.getInt
import com.rabbitc.aicompanion.core.data.db.setInt
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.mood.Appraisal
import com.rabbitc.aicompanion.core.mood.MoodDirective
import com.rabbitc.aicompanion.core.mood.MoodDynamics
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.MoodState
import com.rabbitc.aicompanion.core.mood.ProactivePolicy
import com.rabbitc.aicompanion.core.mood.SilenceController
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.core.plugin.PluginManager
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.tool.ChatToolGate
import com.rabbitc.aicompanion.core.tool.RichComponentSvg
import com.rabbitc.aicompanion.core.tool.ToolCall
import com.rabbitc.aicompanion.core.tool.ToolDirectReply
import com.rabbitc.aicompanion.core.tool.ToolResult
import com.rabbitc.aicompanion.core.reply.BubbleSplitter
import com.rabbitc.aicompanion.core.reply.ChatReply
import com.rabbitc.aicompanion.core.reply.DsmlToolCall
import com.rabbitc.aicompanion.core.reply.PlaceholderEcho
import com.rabbitc.aicompanion.core.reply.ReplyFile
import com.rabbitc.aicompanion.core.relation.RelationRules
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.QuoteSnapshot
import com.rabbitc.aicompanion.core.memory.PreviewTokenCounter
import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.prompt.CareFrequency
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.core.forward.forwardSummarizer
import com.rabbitc.aicompanion.core.chat.ChatDrafts
import com.rabbitc.aicompanion.core.files.FileDoc
import com.rabbitc.aicompanion.core.files.FileTextExtractor
import com.rabbitc.aicompanion.core.files.PdfRasterizer
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.platform.ConversationNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.Base64
import java.util.UUID

/**
 * ChatViewModel 类。
 */
class ChatViewModel(
    private val db: AppDatabase,
    initialCompanionId: Long = 0L,
    /** 只用于读本地 UI 偏好（用户性别）；测试可不传。 */
    private val appContext: Context? = null,
) : ViewModel() {

    private val resolver = AiServiceResolver(db)
    private val client = AiClient()

    /** 当前选中的角色 id，0 表示第一个角色。 */
    val selectedCompanionId = MutableStateFlow(initialCompanionId)

    /**
     * 当前会话 id。
     *
     * 单聊口径是「一个角色一段会话」：这个值只由角色决定，不再接受外部传入的会话 id。
     * 0 表示这个角色还没聊过（会话在第一条消息落库时才建）。
     */
    private val selectedConversationId = MutableStateFlow(0L)

    val companions: StateFlow<List<CompanionEntity>> =
        db.companionDao().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeCompanion: StateFlow<CompanionEntity?> =
        combine(companions, selectedCompanionId) { list, sel ->
            list.firstOrNull { it.id == sel } ?: list.firstOrNull()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * 插件工具调用的小气泡：临时消息，不写数据库、不进 [buildPayload]，
     * 只在「这一轮 AI 用了工具」时和最终回复一起出现。
     */
    private val _toolCallBubbles = MutableStateFlow<List<MessageEntity>>(emptyList())

    /**
     * 旧版本落库的 assistant 消息可能带 DSML 标记或裸工具意图 JSON（截图里的两个白条）。
     * 展示时做只读清洗：工具意图轮整条隐藏，残留标记剥掉；不改数据库。
     */
    private fun sanitizeHistoryForDisplay(message: MessageEntity): MessageEntity? {
        if (message.role != "assistant") return message
        if (DsmlToolCall.isToolIntentOnly(message.content)) return null
        if (!DsmlToolCall.contains(message.content)) return message
        val cleaned = DsmlToolCall.strip(message.content)
        return if (cleaned.isBlank()) null else message.copy(content = cleaned)
    }

    /**
     * 懒加载窗口大小：首屏 20 条，上滑到顶时 [loadOlder] 再往前翻 30 条。
     *
     * 只影响**展示**——上下文 / 摘要 / 记忆抽取仍走 `getLatest` 的完整口径，
     * 不会因为界面只显示 20 条就把 AI 的历史记忆截断。
     */
    private val _visibleLimit = MutableStateFlow(MessagePaging.INITIAL_LIMIT)

    /** 把落库消息（或缓存快照）清洗 + 合并本轮气泡 + 排序，缓存首帧和 Room 结果共用一套口径。 */
    private fun composeMessages(
        rows: List<MessageEntity>,
        bubbles: List<MessageEntity>,
        convId: Long,
    ): List<MessageEntity> =
        (rows.mapNotNull(::sanitizeHistoryForDisplay) + bubbles.filter { it.conversationId == convId })
            .sortedWith(compareBy<MessageEntity> { it.createdAt }.thenBy { it.id })

    /**
     * 当前会话消息流（只含最近 [visibleLimit] 条落库消息 + 本轮临时工具气泡）。
     *
     * 冷启动首帧先用 [RecentMessageCache] 的预热快照立刻渲染，Room 查询回来后立刻覆盖；
     * 缓存只读不写，写操作不用同步它——避免「已删消息还在」这类一致性问题。
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val messages: StateFlow<List<MessageEntity>> =
        combine(activeCompanion, selectedConversationId, _toolCallBubbles, _visibleLimit) { c, sel, bubbles, limit ->
            Quad(c, sel, bubbles, limit)
        }
            .flatMapLatest { (_, sel, bubbles, limit) ->
                val convId = sel
                if (convId > 0) {
                    flow {
                        // 首帧：预热的 40 条快照，按当前窗口截尾，和 Room 的 observeWindow 口径一致
                        val seed = RecentMessageCache.seed(convId)
                        if (!seed.isNullOrEmpty()) {
                            emit(composeMessages(seed.takeLast(limit), bubbles, convId))
                        }
                        emitAll(
                            db.messageDao().observeWindow(convId, limit).map { rows ->
                                composeMessages(rows, bubbles, convId)
                            },
                        )
                    }
                } else {
                    flowOf(bubbles)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())


    /**
     * 会话总数，用来判断「上面还有没有更早消息」。
     *
     * 注意这里必须用 [SharingStarted.Eagerly]：界面只在滚动时用 `hasMore.value` 读取，
     * 不会 collect 这条流；若用 WhileSubscribed，上游 COUNT 查询永远不启动，
     * value 会一直是初始的 false，导致上滑翻页永远不触发。
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val hasMore: StateFlow<Boolean> =
        combine(selectedConversationId, _visibleLimit) { sel, limit -> sel to limit }
            .flatMapLatest { (sel, limit) ->
                if (sel > 0) {
                    db.messageDao().observeCount(sel).map { total -> MessagePaging.hasMore(total, limit) }
                } else {
                    flowOf(false)
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** 上滑加载更早的 30 条；到头后界面不会再调，这里仍单调增，重复调用无害。 */
    fun loadOlder() {
        _visibleLimit.value = MessagePaging.nextLimit(_visibleLimit.value)
    }

    /** combine 四元的容器：Kotlin 的 combine 到四元就写成 data class。 */
    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    /** 附件 id → 本地文件路径，消息气泡靠它把「1 张图片」换成真图。 */
    val attachments: StateFlow<Map<Long, String>> =
        db.attachmentDao().observeAll()
            .map { list -> list.associate { it.id to it.localPath } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * GenerationState 类。
     */
    data class GenerationState(
        val generating: Boolean = false,
        /** 模型正在输出思维链（思考模式）。 */
        val thinking: Boolean = false,
        /**
         * 流式上屏的临时气泡正文（按空行分段），只活在 UI 层、不入库。
         * id 由渲染层按 -1、-2… 生成；落库后清空，用正式消息替换。
         */
        val streamBubbles: List<String> = emptyList(),
        val error: String = "",
    )

    private val _generation = MutableStateFlow(GenerationState())
    val generation: StateFlow<GenerationState> = _generation

    /** 读取时算出的情绪状态；数字只留在代码里，不进 UI。 */
    private val _moodState = MutableStateFlow<MoodState?>(null)
    val moodState: StateFlow<MoodState?> = _moodState

    /** 沉默是否正在生效：已读状态位和「正在输入」都看它。 */
    private val _silenceActive = MutableStateFlow(false)
    val silenceActive: StateFlow<Boolean> = _silenceActive

    /** 待发送的图片附件。 */
    data class PendingAttachment(
        val attachmentId: Long,
        val localPath: String,
        /** 图片是 1 张（1 个 data-url）；PDF 是逐页渲染后的多张。 */
        val dataUrls: List<String> = emptyList(),
        /** 文件类附件才有：抽出来的正文（PDF 只有一句说明，正文靠图）。 */
        val doc: FileDoc? = null,
    ) {
        val isFile: Boolean get() = doc != null
        /** 附件栏里显示的名字。 */
        val label: String get() = doc?.name ?: "图片"
    }

    private val _pendingAttachments = MutableStateFlow<List<PendingAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<PendingAttachment>> = _pendingAttachments

    /**
     * 输入框里正在打的字：只用来重算「本条消息附加多少 Token」的预览，不落库。
     *
     * 摘要内容变化后预览要跟着变；
     * 但真正发消息仍走 [buildPayload] 的同一套筛选，预览不会比实际多报或少报。
     */
    private val _composingText = MutableStateFlow("")

    /** 预览数据的强制刷新信号：从设置页切回、确认记忆后手动打一下。 */
    private val _previewRefresh = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val attachedTokens: StateFlow<PreviewTokenCounter.Breakdown> =
        combine(activeCompanion, _composingText, messages, _previewRefresh) { c, text, msgs, _ ->
            Triple(c, text, msgs)
        }
            .distinctUntilChanged()
            .flatMapLatest { (companion, text, msgs) ->
                if (companion == null) {
                    flowOf(PreviewTokenCounter.Breakdown())
                } else {
                    flow {
                        emit(computeAttachedTokens(companion, text, msgs))
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PreviewTokenCounter.Breakdown())

    /** 输入变化时刷新附加 Token 预览。 */
    fun onComposing(text: String) {
        _composingText.value = text
    }

    /** 摘要开关变化后刷新预览（设置页返回时调用）。 */
    fun refreshAttachedTokens() {
        _previewRefresh.value++
    }

    /** 真实发消息时的同一套筛选口径，这里只读库、不发请求。 */
    private suspend fun computeAttachedTokens(
        companion: CompanionEntity,
        input: String,
        msgs: List<MessageEntity>,
    ): PreviewTokenCounter.Breakdown = withContext(Dispatchers.IO) {
        // 长期记忆 / 灵魂画像功能已移除：这里只统计聊天摘要
        val summary = if (db.appSettingsDao().getBool(
                ChatSummarySettings.KEY_ENABLED, ChatSummarySettings.DEFAULT_ENABLED,
            )
        ) {
            db.conversationDao().getLatest(companion.id)?.summary.orEmpty()
        } else ""
        PreviewTokenCounter.count(summary = summary)
    }

    private var sendJob: Job? = null

    init {
        viewModelScope.launch {
            companions.collect { list ->
                if (list.isNotEmpty() && selectedCompanionId.value == 0L) {
                    selectedCompanionId.value = list.first().id
                }
            }
        }
        // 会话跟着角色走：切到哪个角色就定位到它唯一的那段会话；
        // 还没聊过的角色这里拿到 0，等第一条消息落库时再建。
        viewModelScope.launch {
            activeCompanion
                .map { it?.id }
                .distinctUntilChanged()
                .collect { id ->
                    val nextId = if (id == null) 0L else db.conversationDao().getLatest(id)?.id ?: 0L
                    // 换角色 = 换会话，窗口回到首屏；否则会带着上一个角色的翻页深度进来
                    if (nextId != selectedConversationId.value) {
                        _visibleLimit.value = MessagePaging.INITIAL_LIMIT
                    }
                    selectedConversationId.value = nextId
                    activeCompanion.value?.let { refreshMood(it) }
                }
        }
    }

    /** 从事件表惰性重算当前情绪；不写库、不跑衰减定时器。 */
    suspend fun refreshMood() {
        activeCompanion.value?.let { refreshMood(it) }
    }

    /**
     * 刷新心情。
     *
     * @param companion 角色
     */
    private suspend fun refreshMood(companion: CompanionEntity) {
        val moodEnabled = db.appSettingsDao().getBool(
            ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD,
        )
        if (!moodEnabled) {
            _moodState.value = null
            _silenceActive.value = false
            return
        }
        val events = db.moodEventDao().getByCompanion(companion.id)
        val profile = MoodProfile.from(companion.personalityJson)
        val state = MoodDynamics.at(events, profile, System.currentTimeMillis())
        _moodState.value = state
        _silenceActive.value = SilenceController.isSilent(
            state,
            db.appSettingsDao().getBool(
                ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE,
            ),
        )
    }

    /**
     * 选择Companion。
     *
     * @param id 标识
     */
    fun selectCompanion(id: Long) {
        selectedCompanionId.value = id
    }

    /**
     * 拿到这个角色**唯一**的那段单聊：有就复用，没有才建。
     *
     * 这里是「一个角色一段会话」的最后一道闸。界面上已经没有任何新建会话的入口，
     * 但通知、重试、后台主动消息都可能带着旧会话 id 进来，所以绝不能再按 id 建第二段。
     */
    private suspend fun ensureConversation(companion: CompanionEntity): ConversationEntity {
        db.conversationDao().getLatest(companion.id)?.let {
            selectedConversationId.value = it.id
            return it
        }
        val created = ConversationEntity(companionId = companion.id, title = "与${companion.name}的对话")
        val id = db.conversationDao().upsert(created)
        selectedConversationId.value = id
        return db.conversationDao().getById(id) ?: created.copy(id = id)
    }

    // ---------- 图片附件 ----------

    /** 从系统相册选择后接入：拷贝到应用私有目录并登记附件元数据。 */
    fun addImageAttachment(context: Context, uri: Uri) {
        viewModelScope.launch {
            val pending = withContext(Dispatchers.IO) { buildPendingImage(context, uri) }
            if (pending != null) _pendingAttachments.value = _pendingAttachments.value + pending
        }
    }

    /**
     * 构建Pending图片。
     *
     * @param context 上下文
     * @param uri 资源 URI
     * @return PendingAttachment? 类型结果
     */
    private suspend fun buildPendingImage(context: Context, uri: Uri): PendingAttachment? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "attachments").apply { mkdirs() }
                // 多选会连续落多张图，毫秒时间戳可能撞名，必须带 UUID。
                val dest = File(dir, "img_${System.currentTimeMillis()}_${UUID.randomUUID()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                } ?: return@runCatching null
                val id = db.attachmentDao().upsert(
                    AttachmentEntity(localPath = dest.absolutePath, mimeType = "image/jpeg", sizeBytes = dest.length()),
                )
                val dataUrl = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(dest.readBytes())
                PendingAttachment(id, dest.absolutePath, listOf(dataUrl))
            }.getOrNull()
        }

    // ---------- 语音通话（已移除）----------
    // 通话页、通话记录与 ASR/TTS 客户端都已删除；语音播报只剩聊天页的系统 TTS。
    // 这里保留一段空注释只是为了说明「不要再加回来」。

    /**
     * 从系统文件管理器选文件后接入。
     *
     * 和图片走**完全相同的生命周期**（拷贝到 `filesDir/attachments` → 登记 `attachments` 表 →
     * 消息用 `attachmentIds` 关联），只是多了一步「抽文本」：
     * - 文本 / docx / xlsx → 抽出纯文本，随当前这一轮发出去；
     * - PDF → 逐页渲染成 JPEG（最多 10 页），正文给一句说明，内容靠视觉通道。
     *
     * 抽出来的正文**只进当前轮**，历史里只留 `[文件]` 占位（见 [DshContext]）。
     */
    fun addFileAttachment(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val name = queryDisplayName(context, uri)
                if (!FileTextExtractor.isSupported(name)) {
                    _generation.value = _generation.value.copy(error = "这个格式还不支持：只认文本 / Word(.docx) / Excel(.xlsx) / PDF")
                    return@launch
                }
                // 每个文件单独一个子目录，文件名保持原样：历史占位只显示「[文件]」，
                // 如果把时间戳拼进文件名，回放时就得再反解一次（还解不干净）。
                val dir = File(File(context.filesDir, "attachments"), "doc_${System.currentTimeMillis()}")
                    .apply { mkdirs() }
                val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
                val dest = File(dir, safe)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                } ?: return@launch

                val kind = FileTextExtractor.kindOf(name)
                val companion = activeCompanion.value
                val endpoint = companion?.let { runCatching { resolver.resolve(it) }.getOrNull() }
                // 开了「模型文件解析」就不走本地抽取：原文件交服务商，拿 file_id 引用
                val modelParsing = endpoint?.supportsFileParsing == true

                val doc: FileDoc
                val dataUrls: List<String>
                if (modelParsing) {
                    val fileId = runCatching { DocumentUploader.upload(endpoint!!, dest, name) }
                        .getOrElse { e ->
                            dest.delete()
                            _generation.value = _generation.value.copy(
                                error = "模型解析失败：${e.message}。可在 AI 服务里关闭「模型文件解析」改用本地解析",
                            )
                            return@launch
                        }
                    doc = FileDoc(name = name, text = "", kind = kind, remoteFileId = fileId)
                    dataUrls = emptyList()
                } else {
                    // PDF 只渲染一次：页图和总页数都从同一次结果里取，别为了拿页数再炸一遍
                    val pdf = if (kind == FileDoc.Kind.PDF) PdfRasterizer.rasterize(dest) else null
                    if (pdf != null && pdf.rendered == 0) {
                        _generation.value = _generation.value.copy(error = "这份 PDF 打不开（可能加密或损坏），换个文件试试")
                        return@launch
                    }
                    doc = if (pdf != null) {
                        FileDoc(name = name, text = "", kind = kind, pages = pdf.totalPages)
                    } else {
                        FileTextExtractor.extract(name, dest.readBytes())
                    }
                    dataUrls = pdf?.pages.orEmpty()
                }
                val mime = when (kind) {
                    FileDoc.Kind.PDF -> "application/pdf"
                    FileDoc.Kind.DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    FileDoc.Kind.XLSX -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    FileDoc.Kind.TEXT -> "text/plain"
                }
                val id = db.attachmentDao().upsert(
                    AttachmentEntity(
                        localPath = dest.absolutePath,
                        mimeType = mime,
                        sizeBytes = dest.length(),
                        remoteFileId = doc.remoteFileId,
                    ),
                )
                _pendingAttachments.value = _pendingAttachments.value +
                    PendingAttachment(id, dest.absolutePath, dataUrls, doc)
            }.onFailure {
                _generation.value = _generation.value.copy(error = "文件读取失败：${it.message}")
            }
        }
    }

    /** 从 `content://` 拿到原始文件名；拿不到就按时间戳凑一个。 */
    private fun queryDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return "文件_${System.currentTimeMillis()}.txt"
    }

    /**
     * 从草稿恢复待发附件：草稿里只存元数据 + data-url，不重新读文件（避免恢复时再编码一遍大图）。
     * 原文件已被删除 / 被别处消费掉的条目直接跳过，不让坏草稿卡住聊天页。
     */
    fun restorePendingAttachments(items: List<ChatDrafts.DraftAttachment>) {
        _pendingAttachments.value = items.mapNotNull { d: ChatDrafts.DraftAttachment ->
            if (!java.io.File(d.path).exists()) return@mapNotNull null
            val doc: FileDoc? = if (d.isFile) {
                val kind = runCatching {
                    FileDoc.Kind.valueOf(d.kind)
                }.getOrDefault(FileDoc.Kind.TEXT)
                FileDoc(
                    name = d.name, text = d.text, kind = kind, pages = d.pages,
                    remoteFileId = d.remoteFileId,
                )
            } else null
            PendingAttachment(d.id, d.path, d.dataUrls, doc)
        }
    }

    /**
     * 移除Pending附件。
     *
     * @param attachmentId 附件标识
     */
    fun removePendingAttachment(attachmentId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = _pendingAttachments.value.firstOrNull { it.attachmentId == attachmentId } ?: return@launch
            File(item.localPath).delete()
            db.attachmentDao().delete(attachmentId)
            _pendingAttachments.value = _pendingAttachments.value.filterNot { it.attachmentId == attachmentId }
        }
    }

    // ---------- 发送 ----------

    /**
     * 发送消息。
     *
     * @param input 输入文本
     * @param quote 引用快照
     */
    fun send(input: String, quote: QuoteSnapshot? = null) {
        sendImpl(input, extraContext = "", skipBackgroundLearning = false, quote = quote)
    }

    /**
     * 对局复盘：让 AI 点评一盘下完的棋，但**不在聊天记录里留下那条长棋谱**。
     *
     * 完整棋谱作为一次性背景（[extraContext]）只注入本次 prompt，正文用一句自然短句当引子；
     * 用户消息不落库、不显示（[silentUser]），只有 AI 的点评按正常流程落库出现。这样回看聊天
     * 时不会看到一大段「第1手…第17手」的坐标流水账。
     *
     * 跳过背景学习（关系 / 情绪 / 摘要）：复盘是一次性点评，不该触发关系演化或污染滚动摘要。
     * input 里保留「复盘」字样，让棋类插件的 on_prompt 短路，不再提示 AI 去新开一局。
     */
    fun sendReview(record: String) {
        if (record.isBlank()) return
        // record 是画布页从插件 review action 取回的完整文本：棋谱 + 点评要求（含禁念坐标），
        // 插件侧已把话术写全，这里不再套模板，原样作为一次性背景注入。
        sendImpl(
            input = "帮我复盘点评一下刚才这盘棋",
            extraContext = record.trim(),
            skipBackgroundLearning = true,
            silentUser = true,
        )
    }

    /**
     * 聊天更多面板「直接执行」入口：dispatch 一次插件工具，把 `direct_reply` 作为一条
     * 助手消息落库上屏，不请求模型、不写用户消息、不跑关系 / 情绪 / 摘要演化。
     *
     * 为什么不经 [send]：这是确定性的工具结果（如每日运势），没有自然语言理解需求；
     * 也没有用户发言，记关系演化会把「工具结果」误当角色互动。格式与
     * [com.rabbitc.aicompanion.ui.plugincanvas.PluginCanvasViewModel] 的落库一致——
     * 正文 + ```svg 围栏，走同一套气泡渲染。
     *
     * @return true 表示确实落了一条消息；false 表示插件未启用 / 工具无内容 / 无角色。
     */
    fun runDirectTool(tool: String, args: String, onError: (String) -> Unit = {}) {
        if (tool.isBlank()) return
        val companion = activeCompanion.value ?: run {
            onError("请先创建一个角色")
            return
        }
        val manager = pluginManager() ?: run {
            onError("插件系统未就绪")
            return
        }
        if (_generation.value.generating) return
        viewModelScope.launch {
            _generation.value = GenerationState(generating = true)
            try {
                val conversation = ensureConversation(companion)
                val result = withContext(Dispatchers.IO) {
                    manager.registry.dispatch(
                        ToolCall(
                            id = UUID.randomUUID().toString(),
                            name = tool,
                            arguments = args,
                            conversationId = conversation.id,
                        ),
                    )
                }
                val direct = result.directReply
                if (!result.ok || direct?.hasContent != true) {
                    onError(if (result.ok) "插件没有返回可显示的内容" else "插件执行失败")
                    return@launch
                }
                val content = buildString {
                    if (direct.text.isNotBlank()) append(direct.text.trim())
                    if (direct.svg.isNotBlank()) {
                        if (isNotBlank()) append("\n\n")
                        append("```svg\n").append(direct.svg.trim()).append("\n```")
                    }
                    if (direct.html.isNotBlank()) {
                        if (isNotBlank()) append("\n\n")
                        append("```html\n").append(direct.html.trim()).append("\n```")
                    }
                }
                withContext(Dispatchers.IO) {
                    db.messageDao().upsert(
                        MessageEntity(conversationId = conversation.id, role = "assistant", content = content),
                    )
                    db.conversationDao().touch(conversation.id)
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "直接执行插件工具失败", e)
                onError("插件执行失败")
            } finally {
                _generation.value = GenerationState()
            }
        }
    }

    /**
     * 把另一段会话的**摘要**带进这一轮（文档 §3 的「摘要引入」）。
     *
     * 三条硬约束在这里落地：
     * 1. 先花一次便宜调用压成第三人称要点，**原文 never 进 prompt**；
     * 2. 摘要只作为一次性 user 消息拼进 payload，不写 messages 表——下一轮自动消失；
     * 3. 这一轮跳过关系演化与记忆提取，防止 A 把 B 的经历认领成自己的（记忆污染）。
     */
    fun sendWithBackground(sourceConversationId: Long, focus: String) {
        if (_generation.value.generating) return
        val target = activeCompanion.value ?: run {
            _generation.value = GenerationState(error = "请先创建一个角色")
            return
        }
        sendJob = viewModelScope.launch {
            _generation.value = GenerationState(generating = true)
            runCatching {
                val source = db.conversationDao().getById(sourceConversationId)
                    ?: throw IllegalStateException("源会话不存在")
                val messages = db.messageDao().getLatest(source.id, 60).asReversed()
                val endpoint = resolver.resolve(target)
                val digest = forwardSummarizer().summarize(
                    endpoint = endpoint,
                    sourceLabel = source.title,
                    messages = messages,
                    focus = focus,
                )
                val input = focus.ifBlank { "看一下这段背景，然后我们接着聊。" }
                // sendImpl 会检查「正在生成」；摘要阶段占用了同一状态，这里先放开
                _generation.value = GenerationState()
                sendImpl(
                    input = input,
                    extraContext = digest.render(source.title),
                    skipBackgroundLearning = true,
                )
            }.onFailure { e ->
                android.util.Log.e(TAG, "引入背景失败", e)
                _generation.value = GenerationState(error = "引入背景失败：${e.message}")
            }
        }
    }

    /**
     * 发送Impl。
     *
     * @param input 输入文本
     * @param extraContext extraContext
     * @param skipBackgroundLearning skip背景Learning
     * @param quote 引用快照
     */
    private fun sendImpl(
        input: String,
        extraContext: String,
        skipBackgroundLearning: Boolean,
        quote: QuoteSnapshot? = null,
        /**
         * true = 这一轮不落库用户消息、不显示用户气泡（材料只经 [extraContext] 进 prompt）。
         * 用于棋局结束后的 AI 复盘：完整棋谱很长，落库会刷屏、也显得很人机。
         * AI 的回复仍按正常流程落库显示。userMsgId 用 0，buildPayload 会走
         * 「按 id 查不到就以入参构造 current」的兜底，把它当成当前轮正文。
         */
        silentUser: Boolean = false,
    ) {
        val companion = activeCompanion.value ?: run {
            _generation.value = GenerationState(error = "请先创建一个角色")
            return
        }
        val pendingImages = _pendingAttachments.value
        if ((input.trim().isEmpty() && pendingImages.isEmpty()) || _generation.value.generating) return
        sendJob = viewModelScope.launch {
            _toolCallBubbles.value = emptyList()
            _generation.value = GenerationState(generating = true)
            try {
                val conversation = ensureConversation(companion)
                val userMsgId = if (silentUser) {
                    // 不落库：0 不会命中任何真实消息，buildPayload 用 input 构造 current。
                    0L
                } else {
                    val userMessage = MessageEntity(
                        conversationId = conversation.id,
                        role = "user",
                        content = input.trim(),
                        attachmentIds = pendingImages.joinToString(",") { it.attachmentId.toString() },
                        // 转发那一轮的消息不参与记忆抽取（文档 §3.2 防护第二条）
                        analyzed = skipBackgroundLearning,
                        // 引用快照只用于气泡展示；被引用的原消息本来就在历史里，不重复注入 prompt
                        quoteId = quote?.messageId ?: 0,
                        quoteSender = quote?.sender.orEmpty(),
                        quoteTime = quote?.time ?: 0,
                        quoteContent = quote?.content.orEmpty(),
                    )
                    val id = db.messageDao().upsert(userMessage)
                    pendingImages.forEach { p ->
                        db.attachmentDao().getById(p.attachmentId)?.let {
                            db.attachmentDao().upsert(it.copy(messageId = id))
                        }
                    }
                    _pendingAttachments.value = emptyList()
                    db.conversationDao().touch(conversation.id)
                    id
                }

                // 沉默是本地状态机，不调用 API；沉默期间也不显示「正在输入」。
                // 静默复盘轮是系统触发的一次性请求，不该被沉默闸门拦掉。
                refreshMood(companion)
                if (!silentUser && handleSilenceGate(companion, input.trim(), conversation.id)) return@launch

                val endpoint = resolver.resolve(companion)
                val payload = buildPayload(
                    companion = companion,
                    conversationId = conversation.id,
                    userMsgId = userMsgId,
                    input = input.trim(),
                    // 静默复盘轮不带聊天页残留的待发附件；正常发送才带。
                    imageUrls = if (silentUser) emptyList() else pendingImages.flatMap { it.dataUrls },
                    files = if (silentUser) emptyList() else pendingImages.mapNotNull { it.doc },
                    extraContext = extraContext,
                )

                android.util.Log.d(
                    TAG,
                    "发送请求: model=${endpoint.model} streaming=${endpoint.streaming} " +
                        "fileParsing=${endpoint.supportsFileParsing} messages=${payload.size}",
                )
                // 联网搜索已改成 web-search 插件：服务端 deepseek_web_search 与 JSON Output
                // 互斥，会关掉插件工具协议。这里不再声明服务端联网，只把明确搜索意图
                // 转成一条上下文提示，引导模型调用 web_search 工具。
                val finalPayload = withSearchPluginHint(payload, input)
                val reply = requestWithRegenerate(
                    conversation.id, endpoint, finalPayload, webSearch = false,
                ) ?: return@launch // 重生成后仍失败：原因已由气泡说明，这里只收尾
                afterReply(companion, conversation.id, skipBackgroundLearning, reply, input.trim())
                _generation.value = GenerationState()
            } catch (e: AiException) {
                if (e == AiException.Cancelled) {
                    _generation.value = GenerationState()
                } else {
                    android.util.Log.e(TAG, "发送失败(${e.javaClass.simpleName})", e)
                    publishFailureBubble(e, selectedConversationId.value)
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "发送失败(${e.javaClass.name})", e)
                publishFailureBubble(e, selectedConversationId.value)
            }
        }
    }

    /**
     * DSH 口径的上下文：
     * 稳定 system + 完整 turn 历史 + 动态上下文快照 + 当前 user（仅当前轮带图片 / 文件正文）。
     * 历史里的图片留 `[图片]`、文件留 `[文件]`，避免每次重发整段 base64 或整篇正文。
     */
    private suspend fun buildPayload(
        companion: CompanionEntity,
        conversationId: Long,
        userMsgId: Long,
        input: String,
        imageUrls: List<String>,
        files: List<FileDoc> = emptyList(),
        extraContext: String = "",
    ): List<ChatMessage> {
        val history = db.messageDao()
            .getLatest(conversationId, DshContext.HISTORY_FETCH_LIMIT)
            .asReversed()
        val currentRaw = db.messageDao().getById(userMsgId)
            ?: MessageEntity(
                id = userMsgId,
                conversationId = conversationId,
                role = "user",
                content = input,
            )
        // 出站改写：只改发给 AI 的文本，不动落库 / 用户气泡。
        // 石头剪刀布用它把用户出的拳瞒住 AI（用户自己仍看得见原文）。
        val outboundText = pluginManager()?.onOutbound(currentRaw.content, conversationId)
            ?: currentRaw.content
        val current = if (outboundText == currentRaw.content) currentRaw
            else currentRaw.copy(content = outboundText)
        // 长期记忆 / 灵魂画像功能已移除：不再读候选表、也不再传空列表占位，
        // 只由滚动摘要（historySummary）给模型补更早对话的背景。
        val userGender = UserPrefs.gender(appContext)
        val moodEnabled = db.appSettingsDao().getBool(
            ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD,
        )
        val hints = attachmentHints(history + current)
        // 插件增强：只让 kind 含 prompt 的插件参与，且片段只进动态区。
        // 组装失败绝不能挡住聊天，所以整个调用包在 runCatching 里。
        val pluginContext = runCatching {
            val manager = (appContext?.applicationContext as? com.rabbitc.aicompanion.CompanionApp)
                ?.pluginManager ?: return@runCatching ""
            val ctxJson = buildString {
                append('{')
                append("\"role\":\"").append(companion.name.replace("\"", "\\\"")).append('"')
                append(",\"conversation_id\":").append(conversationId)
                append(",\"text\":\"").append(outboundText.take(200).replace("\"", "\\\"").replace("\n", " ")).append('"')
                append('}')
            }
            manager.onPrompt(ctxJson).joinToString("\n") { frag ->
                buildString {
                    if (frag.injectSkill && frag.skill.isNotBlank()) append(frag.skill)
                    if (frag.fragment.isNotBlank()) {
                        if (isNotBlank()) append('\n')
                        append(frag.fragment)
                    }
                }
            }
        }.getOrDefault("")
        return DshContext.assemble(
            companion = companion,
            relationLocked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false),
            userGender = userGender,
            // 角色叫我的昵称。只进动态快照，改一次不会打穿缓存前缀
            userNickname = UserPrefs.nickname(appContext),
            // 位置 / 天气已完全迁到 location-weather 插件：on_prompt 用缓存 GPS 现算反查
            // 位置、读 on_timer 预抓取的天气块，统一注入动态区。App 侧不再直读注入，
            // 避免同一份数据注入两遍（DshContext 里 pluginContext 已含这两段）。
            userLocation = "",
            weatherContext = "",
            // 单聊滚动摘要：最近 20 轮之外的旧对话，掉出窗口后靠它保持连续；开关关闭时不注入
            historySummary = if (db.appSettingsDao()
                    .getBool(ChatSummarySettings.KEY_ENABLED, ChatSummarySettings.DEFAULT_ENABLED)
            ) {
                db.conversationDao().getById(conversationId)?.summary.orEmpty()
            } else {
                ""
            },
            pluginContext = pluginContext,
            // 工具短目录进稳定区：插件开关不变时逐字节稳定，不会打穿缓存前缀。
            toolCatalog = if (ChatToolGate.ENABLED) pluginManager()?.toolCatalog().orEmpty() else "",
            // 语音播报开着时，让模型知道用户真能听到它说话（只进可变快照）
            voiceEnabled = appContext?.let {
                com.rabbitc.aicompanion.core.voice.VoiceSettings.isTtsEnabled(it)
            } ?: false,
            history = history,
            current = current,
            currentImages = imageUrls,
            currentFiles = files,
            attachmentLabels = hints.labels,
            attachmentFileIds = hints.fileIds,
            extraContext = extraContext,
            moodState = if (moodEnabled) _moodState.value else null,
            moodProfile = MoodProfile.from(companion.personalityJson),
            moodEnabled = moodEnabled,
            reduceCareFrequency = db.appSettingsDao().getBool(
                CareFrequency.KEY_ENABLED, CareFrequency.DEFAULT_ENABLED,
            ),
        ).messages
    }

    /**
     * AttachmentHints 类。
     */
    private data class AttachmentHints(
        val labels: Map<Long, String>,
        val fileIds: Map<Long, String>,
    )

    /**
     * 附件 id → 历史占位文字（`[图片]` / `[文件]`）与服务商 file_id。
     *
     * 为什么要查库：`MessageEntity` 里只存了 id，光凭 id 分不清是图还是文档，也拿不到
     * 服务商解析返回的 file_id。一次批量查询把两件事都取回来。
     */
    private suspend fun attachmentHints(messages: List<MessageEntity>): AttachmentHints {
        val ids = messages.asSequence()
            .flatMap { it.attachmentIds.split(",").asSequence() }
            .mapNotNull { it.trim().toLongOrNull() }
            .distinct()
            .toList()
        if (ids.isEmpty()) return AttachmentHints(emptyMap(), emptyMap())
        val rows = db.attachmentDao().getByIds(ids)
        val labels = rows.associate { a ->
            a.id to if (a.mimeType.startsWith("image/")) {
                "[图片]"
            } else {
                "[文件]"
            }
        }
        val fileIds = rows.filter { it.remoteFileId.isNotBlank() }
            .associate { it.id to it.remoteFileId }
        return AttachmentHints(labels, fileIds)
    }

    /**
     * 插件Manager相关处理。
     * @return PluginManager? 类型结果
     */
    private fun pluginManager(): PluginManager? =
        (appContext?.applicationContext as? CompanionApp)?.pluginManager

    /**
     * 延迟加载式插件工具调用编排。
     *
     * 为什么不用原生 `tools` 数组：Chat Completion API 不支持延迟加载，改动顶层 tools
     * 会改变请求开头的提示词，DeepSeek 的前缀缓存就命中不了。这里的做法是：
     * 1. 工具短目录放 stable system（只有开关变化时才变）；
     * 2. 模型在 JSON 回复里给 tool_call，客户端解析；
     * 3. 需要完整用法 / 参数不合法时，把 SKILL 追加到历史尾部，不动开头；
     * 4. 执行结果回填后再请求一次，才让模型说人话。
     *
     * 工具轮不落库、不上屏；只有最后一轮正常回复交给 [afterReply]。
     */
    private suspend fun requestReplyWithTools(
        conversationId: Long,
        endpoint: AiEndpointConfig,
        payload: List<ChatMessage>,
        webSearch: Boolean,
    ): String {
        val manager = pluginManager()
        val registry = manager?.registry
        if (manager == null || registry == null || !ChatToolGate.ENABLED ||
            registry.catalogText().isBlank()
        ) {
            return requestReply(conversationId, endpoint, payload, webSearch)
        }

        var working = payload
        var last = ""
        // 只记录真正 dispatch 过的工具；load_skill 只是读说明，不算「调用了工具」。
        // value 是气泡文案：失败的工具也给用户一条明确提示，而不是只在给模型的注入里写失败。
        val bubbles = linkedMapOf<String, String>()
        // 记录最近一次成功的工具结果，仅用于「模型没产出正文」时的日志诊断；
        // 不再拿它伪造一条助手消息——AI 输出空就如实报错，不替它编话。
        var lastGoodToolContent: String? = null

        // 工具气泡是临时的：不写库、不进下一次 buildPayload，只跟这一轮的回复一起显示。
        /**
         * 发布气泡。
         */
        fun publishBubbles() {
            if (bubbles.isEmpty()) return
            val now = System.currentTimeMillis()
            _toolCallBubbles.value = bubbles.values.toList().mapIndexed { index, text ->
                MessageEntity(
                    id = -(index + 2).toLong(),
                    conversationId = conversationId,
                    role = "tool",
                    content = text,
                    createdAt = now + index,
                )
            }
        }

        loop@ for (round in 0 until MAX_TOOL_ROUNDS) {
            // 联网工具是服务端 tool，只在第一轮带；后续是客户端工具回填轮。
            last = requestReply(conversationId, endpoint, working, webSearch && round == 0)
            // 模型有时只说「我去查一下」却不带 tool_calls（表态型弱回复）。
            // 第一轮遇到这种情况，注入强提示再要一次工具调用，避免空转。
            if (round == 0 && isPromiseWithoutTool(last)) {
                // 带上 web_search 的完整用法，明确要求用 tool_calls，而不是只表态。
                val skill = manager.skillFor("web_search").take(MAX_SKILL_INJECT_CHARS)
                val retry = requestReply(
                    conversationId, endpoint,
                    working + injectedNote(
                        "你上一条只说要去查，却没有调用任何工具——这是不允许的。" +
                            "如果问题涉及外部事实或最新情况，必须立刻用 tool_calls 调用 web_search；" +
                            "如果是本地导航/位置，就调用对应插件工具。" +
                            "不要输出「工具出错了 / 插件工具调用失败」这类编造的失败，也不要只在正文里说要去查。" +
                            if (skill.isBlank()) "" else "\n\nweb_search 用法：\n$skill",
                    ),
                    webSearch = false,
                )
                if (ChatReply.parse(retry).toolCalls.isNotEmpty()) last = retry
            }
            val intents = ChatReply.parse(last).toolCalls
            if (intents.isEmpty()) break@loop
            // 模型自己的工具意图留在历史里，让下一轮知道它刚才想干什么。
            // DSML 标记先归一成干净 JSON，否则下一轮模型会照着历史里的标记复述。
            working = working + ChatMessage("assistant", DsmlToolCall.normalizeForHistory(last))
            val directParts = mutableListOf<ToolDirectReply>()

            for (intent in intents) {
                android.util.Log.d(TAG, "插件工具意图: action=${intent.action} name=${intent.name}")
                when {
                    intent.isLoadSkill -> {
                        val skill = manager.skillFor(intent.name)
                        if (skill.isBlank()) {
                            working = working + injectedNote(
                                "插件工具调用失败，因此无法获取${registry.briefOf(intent.name)}；" +
                                    "该工具没有可加载的说明。",
                            )
                        } else {
                            working = working + injectedNote(
                                "已加载插件工具「${intent.name}」的完整用法（客户端注入，不是用户新消息）。" +
                                    "请按下面的调用协议给出 tool_calls，不要再请求加载。\n\n" +
                                    skill.take(MAX_SKILL_INJECT_CHARS),
                            )
                        }
                    }

                    intent.isInvoke -> {
                        val label = manager.displayNameForTool(intent.name)
                        val error = registry.validateArgs(intent.name, intent.arguments)
                        if (error != null) {
                            recordToolBubble(bubbles, intent.name, "「$label」工具调用失败")
                            val skill = manager.skillFor(intent.name)
                            working = working + injectedNote(
                                "上次工具参数不合法：$error。下面是该工具的完整用法，请重新给出 tool_call。" +
                                    if (skill.isBlank()) "" else "\n\n" + skill.take(MAX_SKILL_INJECT_CHARS),
                            )
                        } else {
                            // 插件声明了 Android 危险权限（当前是定位）时，先弹系统授权框。
                            // 没有前台 Activity / 用户拒绝就跳过执行，按无权限处理。
                            val ctx = appContext
                            val needed = manager.permissionsForTool(intent.name)
                                .firstOrNull { !SystemPermissionRequester.isGranted(ctx, it) }
                            if (ctx != null && needed != null &&
                                !SystemPermissionRequester.request(ctx, needed)
                            ) {
                                recordToolBubble(bubbles, intent.name, "「$label」需要系统权限")
                                working = working + injectedNote(
                                    "插件工具「${intent.name}」需要的系统权限未授予，本次未能执行；" +
                                        "请根据这句话告诉用户需要到系统设置里开启相应权限，不要编造工具结果。",
                                )
                                continue
                            }
                            val result = registry.dispatch(
                                ToolCall(
                                    id = UUID.randomUUID().toString(),
                                    name = intent.name,
                                    arguments = intent.arguments,
                                    conversationId = conversationId,
                                ),
                            )
                            // 流程引导（如游戏中误调开局工具）不是插件故障：不显示失败灰字，
                            // 把插件给的 guidance 作为下一轮强提示回灌给模型，避免它在工具调用里打转。
                            val flowGuide = result.flowGuide()
                            if (!result.ok) {
                                if (flowGuide == null) {
                                    recordToolBubble(
                                        bubbles, intent.name,
                                        if (result.systemError) "「$label」插件出错了" else "「$label」插件调用失败",
                                    )
                                }
                            } else {
                                if (result.content.isNotBlank()) lastGoodToolContent = result.content
                                if (result.directReply?.hasContent != true) {
                                    recordToolBubble(bubbles, intent.name, "调用了「$label」插件")
                                }
                            }
                            if (result.directReply?.hasContent == true) {
                                // 工具自带可直接上屏的内容：作为最终回复，不再回传 AI。
                                directParts += result.directReply!!
                            } else {
                                working = working + toolResultNote(intent.name, result, registry.briefOf(intent.name))
                            }
                        }
                    }

                    else -> working = working + injectedNote(
                        "插件工具调用失败，因此无法获取${registry.briefOf(intent.name)}；" +
                            "工具意图无法识别。",
                    )
                }
            }

            if (directParts.isNotEmpty()) {
                publishBubbles()
                return directReplyJson(directParts)
            }
        }
        publishBubbles()
        // 极端情况下模型一直在 tool_calls 里打转：再给一次「不许调用」的兜底请求，
        // 避免把空的 JSON 意图当成 assistant 正文落库显示。
        if (ChatReply.parse(last).toolCalls.isNotEmpty()) {
            working = working + injectedNote(
                "本轮插件工具调用已达上限，请不要再调用工具，直接根据已有信息用 text 回复用户。",
            )
            last = requestReply(conversationId, endpoint, working, webSearch = false)
        }
        // 最后一次仍只有工具意图 / DSML 残留 / 空正文（如模型输出 `{}`）时，
        // 不再伪造一条文案落进聊天气泡——那等于替模型编了一句话。只在错误条说明，
        // 由调用方捕获后设置 GenerationState(error)，不写库、不进上下文。
        val finalReply = ChatReply.parse(last)
        if (finalReply.toolCalls.isNotEmpty() || DsmlToolCall.isToolIntentOnly(last) ||
            (finalReply.displayText.isBlank() && finalReply.files.isEmpty() && finalReply.images.isEmpty())
        ) {
            android.util.Log.w(
                TAG,
                "工具后模型没有给出可用正文，raw=${last.take(400)}；" +
                    "hasToolResult=${lastGoodToolContent != null}",
            )
            throw AiException.EmptyOutput
        }
        return last
    }

    /**
     * 表态型弱回复：模型说「我去查一下 / 我帮你搜搜」但没带任何 tool_calls。
     * 只在第一轮判定，避免工具回填轮的正常正文被误伤。
     */
    private fun isPromiseWithoutTool(raw: String): Boolean {
        val reply = ChatReply.parse(raw)
        if (reply.toolCalls.isNotEmpty() || reply.silent) return false
        // 两类：①整句就是一句短表态；②表态 + 工具失败口径（模型没调用工具却编失败）。
        val text = reply.displayText.replace(Regex("[\\s，。！？、…\\u2014\\u201c\\u201d]+"), "")
        if (text.isEmpty() || text.length > 160) return false
        if (text.contains("插件工具调用失败") || text.contains("工具出错了") ||
            text.contains("无法获取")
        ) return true
        if (text.length > 30) return false
        return PROMISE_PATTERN.matches(text)
    }

    /**
     * 富组件 SVG 的配色取当前主题语义色，SVG 才能跟着换肤；取不到时用中性灰阶兜底。
     * 十六进制串直接嵌进 SVG 的 fill/stroke，不写死任何具体色值。
     */
    private fun componentPalette(): RichComponentSvg.Palette {
        val ctx = appContext
        /**
         * hex相关处理。
         *
         * @param attr attr
         * @param fallback fallback
         * @return String 类型结果
         */
        fun hex(attr: Int, fallback: Int): String = if (ctx == null) "#888888"
            else String.format("#%06X", 0xFFFFFF and ThemeStyle.color(ctx, attr).let {
                if (it == 0) fallback else it
            })
        return RichComponentSvg.Palette(
            accent = hex(com.rabbitc.aicompanion.R.attr.mcAccent, 0x3B82F6),
            soft = hex(com.rabbitc.aicompanion.R.attr.mcAccentSoft, 0xE8EEFF),
            text = hex(com.rabbitc.aicompanion.R.attr.mcAccentDeep, 0x1F2937),
            subText = hex(com.rabbitc.aicompanion.R.attr.mcAccentDeep, 0x6B7280),
        )
    }

    /** 把插件的直接回复拼成 ChatReply 能解析的 JSON，交给 [afterReply] 统一落库。 */
    private fun directReplyJson(parts: List<ToolDirectReply>): String = buildJsonObject {
        put(
            "text",
            parts.mapNotNull { it.text.takeIf(String::isNotBlank) }.joinToString("\n\n"),
        )
        val images = buildJsonArray {
            parts.forEach { part ->
                if (part.html.isNotBlank()) {
                    add(buildJsonObject {
                        put("type", "html")
                        put("content", part.html.take(60_000))
                    })
                }
                if (part.svg.isNotBlank()) {
                    add(buildJsonObject {
                        put("type", "svg")
                        put("content", part.svg.take(60_000))
                    })
                }
                // 富组件画成自包含 SVG，走和图片一样的落库 / 渲染链，不新增气泡类型。
                if (part.components.isNotEmpty()) {
                    RichComponentSvg.renderAll(part.components, componentPalette()).forEach { svg ->
                        add(buildJsonObject {
                            put("type", "svg")
                            put("content", svg.take(60_000))
                        })
                    }
                }
            }
        }
        if (images.isNotEmpty()) put("image", images)
        val files = buildJsonArray {
            parts.flatMap { it.files }.take(5).forEach { file ->
                add(buildJsonObject {
                    put("name", file.name.take(60))
                    put("content", file.content.take(200_000))
                })
            }
        }
        if (files.isNotEmpty()) put("file", files)
    }.toString()

    /** 客户端注入的说明走 user 角色，包一层标记，避免模型误认为是用户刚说的话。 */
    private fun injectedNote(text: String): ChatMessage =
        ChatMessage("user", DshContext.CONTEXT_HEADER + "\n" + text + "\n" + DshContext.CONTEXT_FOOTER)

    /**
     * 结果回填，两类失败分开处理（与 rules_tool_failure 一致）：
     * - ok=false 且非 [ToolResult.systemError]：工具正常运行给出的说明性失败，把 error 原文给模型如实转述；
     * - 崩溃 / 超时等运行时异常：只给「工具出错了」的口径，不把 Key / 网络 / 限流原因喂给模型复述。
     */
    private fun toolResultNote(name: String, result: ToolResult, brief: String): ChatMessage {
        val target = brief.ifBlank { name }
        val flowGuide = result.flowGuide()
        val body = when {
            result.ok ->
                "工具 $name 调用成功，结果如下（客户端注入，不是用户新消息）：\n" +
                    result.content.take(MAX_TOOL_RESULT_CHARS)
            result.systemError ->
                "工具 $name 运行出错或超时（客户端注入，不是用户新消息）。" +
                    "这是工具故障，请如实告诉用户“工具出错了，因此无法获取$target”，" +
                    "不要解释技术原因，不要复述错误文本，也不要编造结果。"
            !flowGuide.isNullOrBlank() ->
                "工具 $name 返回的是流程引导（客户端注入，不是用户新消息）。" +
                    "这不是故障，不要转述给用户，也不要重新调用 $name。" +
                    "请严格按下面的指引继续本轮，需要工具时只调用一次：\n$flowGuide"
            else ->
                "工具 $name 返回了说明性失败，不是崩溃（客户端注入，不是用户新消息）。" +
                    "结果如下，请把其中的 error 说明如实转述给用户，不要说工具出错了，" +
                    "也不要编造结果：\n" + result.content.take(MAX_TOOL_RESULT_CHARS)
        }
        return injectedNote(body)
    }

    /**
     * 发一次聊天请求。
     *
     * JSON Output 把非 JSON 内容替换成空格时，content 可能只剩空白（DeepSeek 文档明确提过）。
     * 这时必须保持 JSON 模式重试，但**不能原样重试**——实测模型会连续吐空白或退化成工具意图。
     * 在尾部追加一条「直接给正文」的注入，只动请求尾部，不打穿稳定区前缀缓存。
     */
    private suspend fun requestReply(
        conversationId: Long,
        endpoint: AiEndpointConfig,
        payload: List<ChatMessage>,
        webSearch: Boolean,
    ): String {
        // JSON Output 下部分模型（实测 deepseek-flash）会整段吐空格，加提示也救不回来。
        // 三级降级：JSON 原样 → JSON + 提示 → 关掉 response_format 走自然语言。
        /**
         * call相关处理。
         *
         * @param list 列表
         * @param json json
         * @return String 类型结果
         */
        suspend fun call(list: List<ChatMessage>, json: Boolean): String =
            if (endpoint.streaming) {
                streamReply(conversationId, endpoint, list, jsonOutput = json, webSearch = webSearch)
            } else {
                client.completeChat(
                    endpoint, list, allowTools = true, jsonOutput = json, webSearch = webSearch,
                )
            }

        /**
         * blank相关处理。
         *
         * @param s s
         * @return Boolean 类型结果
         */
        fun blank(s: String): Boolean {
            val p = ChatReply.parse(s)
            return !p.silent && p.toolCalls.isEmpty() && p.displayText.isBlank() &&
                p.files.isEmpty() && p.images.isEmpty()
        }

        var raw = call(payload, true)
        android.util.Log.d(TAG, "模型原始输出(${raw.length}): ${raw.take(1000)}")
        // 工具意图轮的 text 本来就为空，不能再触发「空内容重试」——那会白白多打一次 API。
        if (!webSearch && blank(raw)) {
            android.util.Log.w(TAG, "模型返回空内容，保持 JSON 模式重试一次；raw=${raw.take(400)}")
            val retryPayload = payload + injectedNote(
                "上一轮没有产出可解析的 JSON 正文。请直接输出一个完整的 JSON 对象，" +
                    "必须包含 text 字段并写出给对方看的回答；本轮不要再调用工具，" +
                    "也不要说「插件工具调用失败」——如果前面已有工具结果，就根据结果回答。",
            )
            raw = call(retryPayload, true)
            android.util.Log.d(TAG, "空内容重试后(${raw.length}): ${raw.take(1000)}")
            if (blank(raw)) {
                // 两次都只剩空格：这个模型在该 response_format 下出不来正文。
                // 关掉 response_format，但**不能放弃 JSON 工具协议**——否则模型改说自然语言，
                // web_search 这类需要工具的意图就永远调不出来。
                android.util.Log.w(TAG, "JSON 模式连续空内容，关闭 response_format 再试一次")
                raw = call(
                    payload + injectedNote(
                        "上一轮没有输出内容。请直接输出一个完整的 JSON 对象（不要代码围栏），" +
                            "必须包含 text 字段写出给对方看的回答。用户若要表格、查路线/位置、" +
                            "联网搜索，请在 tool_calls 数组里给出 invoke，" +
                            "name 用上面列过的工具名——你有这些能力，别用文字推脱或假装完成。",
                    ),
                    json = false,
                )
                android.util.Log.d(TAG, "无 response_format 降级后(${raw.length}): ${raw.take(1000)}")
            }
        }

        // 占位符回显：模型把历史里的 `[图片]` / `[文件]` 当正文原样吐回来（实测传过 md 后会模仿）。
        // 这类回复没有任何可上屏内容，不能落库成气泡。带上增强提示词强制重生成一次；
        // 只有真正附了 file/image 的回复才不算回显——那种是模型真的在发文件。
        /**
         * 是否为Echo。
         *
         * @param s s
         * @return Boolean 类型结果
         */
        fun isEcho(s: String): Boolean {
            val p = ChatReply.parse(s)
            return !p.silent && p.toolCalls.isEmpty() && p.files.isEmpty() && p.images.isEmpty() &&
                PlaceholderEcho.isEcho(p.text)
        }
        if (!webSearch && isEcho(raw)) {
            android.util.Log.w(TAG, "模型回显附件占位符，增强提示词强制重生成；raw=${raw.take(400)}")
            val echoNote = PromptTemplates.snippet("placeholder_retry").trim()
            raw = call(payload + injectedNote(echoNote), true)
            android.util.Log.d(TAG, "占位回显重试后(${raw.length}): ${raw.take(1000)}")
            // 重试仍回显 / 空：关闭 response_format 再要一次，避免被 JSON 模式卡在占位符上。
            if (isEcho(raw) || blank(raw)) {
                android.util.Log.w(TAG, "回显重试无效，关闭 response_format 再试一次")
                raw = call(payload + injectedNote(echoNote), json = false)
                android.util.Log.d(TAG, "回显无格式降级后(${raw.length}): ${raw.take(1000)}")
                if (isEcho(raw) || blank(raw)) throw AiException.EmptyOutput
            }
        }
        return raw
    }

    /**
     * 发送层：可恢复失败（网络 / 服务端 / 限流 / 空输出）自动再打一次，带增强提示词，
     * 只追加到请求尾部、不打穿稳定 system 前缀。Key 错误 / 余额不足 / 参数错误 /
     * 用户取消一律不重试——那些重试只会再扣一次请求、拿到同一个错。
     *
     * @return 成功返回原文；重生成后仍失败返回 null，调用方直接收尾（原因已由气泡说明）。
     */
    private suspend fun requestWithRegenerate(
        conversationId: Long,
        endpoint: AiEndpointConfig,
        payload: List<ChatMessage>,
        webSearch: Boolean,
    ): String? {
        for (attempt in 0..AiFailurePolicy.MAX_REGENERATE) {
            try {
                return requestReplyWithTools(conversationId, endpoint, payload, webSearch)
            } catch (e: AiException) {
                if (e == AiException.Cancelled) throw e
                if (attempt >= AiFailurePolicy.MAX_REGENERATE || !AiFailurePolicy.retryable(e)) throw e
                android.util.Log.w(
                    TAG, "发送失败(${e.javaClass.simpleName})，增强提示词自动重生成；" +
                        "reason=${AiFailurePolicy.reason(e)}",
                )
                _generation.value = GenerationState(generating = true)
                _toolCallBubbles.value = emptyList()
                val retryPayload = payload + injectedNote(
                    AiFailurePolicy.regenerateNote(AiFailurePolicy.reason(e)),
                )
                return requestReplyWithTools(conversationId, endpoint, retryPayload, webSearch)
            }
        }
        return null
    }

    /**
     * 发送失败后在消息流里留一条居中的灰色说明（role=system → [MessageAdapter] 的居中样式）。
     *
     * 只活在 UI 层的临时气泡：不写库、不进 [buildPayload]、不进摘要，下次发送时清空。
     * 这样用户能看到「为什么这条没回」，又不会把故障塞进角色记忆里反复污染上下文。
     */
    private fun publishFailureBubble(e: Throwable, conversationId: Long) {
        val text = "发送失败：${AiFailurePolicy.reason(e)}"
        _toolCallBubbles.value = listOf(
            MessageEntity(
                id = -100L,
                conversationId = conversationId,
                role = "system",
                content = text,
                createdAt = System.currentTimeMillis(),
            ),
        )
        _generation.value = GenerationState()
    }

    /**
     * 用户明确要求联网时，加一条上下文提示引导模型调用 web_search 插件工具。
     * 不再走服务端 deepseek_web_search（与 JSON Output 互斥，会废掉插件工具协议）。
     */
    private fun withSearchPluginHint(payload: List<ChatMessage>, input: String): List<ChatMessage> {
        if (!WebSearchTrigger.matches(input)) return payload
        val index = payload.indexOfLast { it.role == "user" }
        if (index < 0) return payload
        val hint = "\n\n[系统提示：用户要求联网搜索，请调用 web_search 工具获取最新信息；" +
            "不要只说「我帮你查一下」而不调用工具，也不要回答无法联网。]"
        return payload.toMutableList().also {
            val current = payload[index]
            it[index] = current.copy(content = current.content.trimEnd() + hint)
        }
    }

    /** 流式只负责上屏；落库交给 [afterReply]，因为要先决定这轮是不是沉默。 */
    private suspend fun streamReply(
        conversationId: Long,
        endpoint: AiEndpointConfig,
        payload: List<ChatMessage>,
        jsonOutput: Boolean = true,
        webSearch: Boolean = false,
    ): String {
        var raw = ""
        var fullText = ""
        client.streamChat(
            endpoint, payload, allowTools = true, jsonOutput = jsonOutput, webSearch = webSearch,
        ).collect { event ->
            when (event) {
                is OpenAiCompatibleClient.StreamEvent.Delta -> {
                    raw += event.text
                    // 从增量 JSON 里只抠出 text 正文（没解析出正文前上屏为空，绝不把 JSON 露给用户），
                    // 再按空行切成多条临时气泡。整段 raw 每次重算，BubbleSplitter 的已定段保持稳定，
                    // 只有最后一段随字增长；落库后这些 id<0 的气泡会被正式消息替换。
                    val body = ChatReply.streamPreview(raw)
                    val bubbles = BubbleSplitter.split(body)
                    _generation.value = _generation.value.copy(
                        thinking = false,
                        streamBubbles = bubbles,
                    )
                }
                is OpenAiCompatibleClient.StreamEvent.ReasoningDelta -> {
                    _generation.value = _generation.value.copy(thinking = true)
                }
                is OpenAiCompatibleClient.StreamEvent.Completed -> {
                    fullText = event.fullText.ifBlank { raw }
                }
            }
        }
        return fullText
    }

    /**
     * 一次调用拆出的多条气泡：正文里的空行（双换行）就是一次连发。
     * 第一条立刻落（带附件），后面每条隔约 0.9 秒再落，像真人连着发微信。
     */
    private suspend fun persistReply(
        companion: CompanionEntity,
        conversationId: Long,
        reply: ChatReply,
        moodHint: String = "",
    ) {
        val parts = reply.bubbles()
        val body = parts.firstOrNull().orEmpty()
        val generated = saveReplyFiles(reply.files)
        if (body.isBlank() && generated.isEmpty()) {
            _generation.value = GenerationState(error = "AI 未返回内容")
            return
        }
        val messageId = db.messageDao().upsert(
            MessageEntity(
                conversationId = conversationId,
                role = "assistant",
                content = body,
                attachmentIds = generated.joinToString(",") { it.toString() },
                relationDelta = reply.relation?.delta ?: 0,
                moodHint = moodHint,
            ),
        )
        generated.forEach { id ->
            db.attachmentDao().getById(id)?.let {
                db.attachmentDao().upsert(it.copy(messageId = messageId))
            }
        }
        db.conversationDao().touch(conversationId)

        // 第一条正式消息已经落库：此刻撤掉流式临时气泡，让 Room 的正式气泡无缝接上。
        // 放在落库之后而不是解析之后，是为了避免出现「临时气泡没了、正式气泡还没到」的空窗。
        if (_generation.value.streamBubbles.isNotEmpty()) {
            _generation.value = _generation.value.copy(streamBubbles = emptyList())
        }

        // 用户已经退出这个会话时，消息算未读并给一条系统通知；还在聊天页就不打扰。
        // 用本轮自己的 companion，不读 activeCompanion：后台生成期间可能已经切到别的角色。
        if (!ConversationPresence.isShowingSingle(companion.id)) {
            db.companionDao().addUnread(companion.id)
            appContext?.let {
                ConversationNotifier.notifySingle(
                    context = it,
                    companionId = companion.id,
                    companionName = companion.name,
                    content = body.ifBlank { "发来了 ${generated.size} 个文件" },
                )
            }
        }

        // 连发段：只落正文，不再重复带附件 / 关系变化 / 情绪提示
        parts.drop(1).forEach { part ->
            delay(900)
            db.messageDao().upsert(
                MessageEntity(conversationId = conversationId, role = "assistant", content = part),
            )
            db.conversationDao().touch(conversationId)
        }
    }

    /**
     * JSON 里的 `file` 数组落成本地附件卡片。
     *
     * 本期只收纯文本（模型不生成 docx / pdf）；文件名做路径清洗，
     * 内容上限 20 万字，避免一份超大输出把数据库和列表拖垮。
     */
    private suspend fun saveReplyFiles(files: List<ReplyFile>): List<Long> =
        withContext(Dispatchers.IO) {
            val ctx = appContext ?: return@withContext emptyList()
            files.mapIndexedNotNull { index, file ->
                runCatching {
                    val dir = File(File(ctx.filesDir, "attachments"), "out_${System.currentTimeMillis()}_$index")
                        .apply { mkdirs() }
                    val safe = file.name
                        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        .take(60)
                        .ifBlank { "输出_$index.txt" }
                    val dest = File(dir, safe)
                    dest.writeText(file.content)
                    db.attachmentDao().upsert(
                        AttachmentEntity(
                            localPath = dest.absolutePath,
                            mimeType = "text/plain",
                            sizeBytes = dest.length(),
                        ),
                    )
                }.getOrNull()
            }
        }

    /**
     * 沉默闸门：返回 true 表示这一轮已经被沉默接管，不要再调 API。
     *
     * 哄成功给 +2 好感度（比平常 +5 小，但比不哄好）；失败只记次数，不假装成功。
     */
    private suspend fun handleSilenceGate(
        companion: CompanionEntity,
        input: String,
        conversationId: Long,
    ): Boolean {
        val silenceEnabled = db.appSettingsDao().getBool(
            ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE,
        )
        val state = _moodState.value ?: return false
        if (!SilenceController.isSilent(state, silenceEnabled)) return false
        val silence = state.silence ?: return false
        val now = System.currentTimeMillis()
        val comfortEnabled = db.appSettingsDao().getBool(
            ProactivePolicy.KEY_COMFORT_ENABLED, ProactivePolicy.DEFAULT_COMFORT,
        )
        if (comfortEnabled && Appraisal.isSoothing(input)) {
            val success = SilenceController.sootheBreaks(silence)
            val count = if (success) 0 else silence.sootheCount + 1
            db.moodEventDao().insert(
                MoodDynamics.soothe(state, now, success, count).copy(companionId = companion.id),
            )
            refreshMood(companion)
            if (success) {
                applyAffinityBonus(companion, 2, "哄好了")
                return false // 继续正常回复，语气由 MoodPrompt 的「刚缓过来」带余温
            }
            insertSilencePlaceholder(conversationId, "她还没缓过来")
            _generation.value = GenerationState()
            return true
        }
        insertSilencePlaceholder(conversationId, "她现在不想说话")
        _generation.value = GenerationState()
        return true
    }

    /**
     * insert静默占位相关处理。
     *
     * @param conversationId 会话标识
     * @param note note
     */
    private suspend fun insertSilencePlaceholder(conversationId: Long, note: String) {
        db.messageDao().upsert(
            MessageEntity(
                conversationId = conversationId,
                role = "assistant",
                content = MoodDirective.silence(note),
                analyzed = true, // 沉默占位不进记忆提取
            ),
        )
        db.conversationDao().touch(conversationId)
    }

    /** 把一次关系变化写回档案；好感度变化才记曲线。 */
    private suspend fun commitRelation(
        fresh: CompanionEntity,
        current: com.rabbitc.aicompanion.core.relation.RelationProfile,
        updated: com.rabbitc.aicompanion.core.relation.RelationProfile,
        note: String,
    ) {
        val stage = when (updated.tier) {
            AffinityTier.HOSTILE, AffinityTier.COLD, AffinityTier.STRANGER -> "初识"
            AffinityTier.ACQUAINTED, AffinityTier.CLOSE -> "熟悉"
            AffinityTier.INTIMATE -> "亲密"
            AffinityTier.DEVOTED -> "稳定"
        }
        db.companionDao().upsert(
            fresh.copy(
                personalityJson = RelationCodec.write(fresh.personalityJson, updated),
                relationshipStage = stage,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        val diff = updated.affinity - current.affinity
        if (diff != 0) {
            db.relationPointDao().insert(
                RelationPointEntity(
                    companionId = fresh.id,
                    value = updated.affinity,
                    delta = diff,
                    note = note.take(60),
                ),
            )
        }
        android.util.Log.i("Relation", "关系演化：${current.summary()} -> ${updated.summary()}（$note）")
    }

    /** 哄好之后的小额正反馈。 */
    private suspend fun applyAffinityBonus(companion: CompanionEntity, delta: Int, reason: String) {
        val fresh = db.companionDao().getById(companion.id) ?: return
        val current = RelationCodec.read(fresh.personalityJson)
        val locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false)
        if (locked) return
        val (updated, note) = RelationRules.apply(
            current, RelationDirective(delta = delta, reason = reason), RelationPolicy(locked = false),
        )
        if (updated != current) commitRelation(fresh, current, updated, note)
    }

    /**
     * 把 JSON 里的 `relation` 表态落到实处。
     * 指令从 [ChatReply] 里取，不再扫正文哨兵。
     */
    /** @return 本轮关系是否真的变了。 */
    private suspend fun applyRelationDirective(
        companion: CompanionEntity,
        conversationId: Long,
        directive: RelationDirective?,
    ): Boolean {
        val fresh = db.companionDao().getById(companion.id) ?: return false
        val current = RelationCodec.read(fresh.personalityJson)
        val locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false)
        // 升格要有用户近期表态、降格要走隐藏冷静期：用本轮自己的会话，不受后台期间切换角色影响
        val recentUserTexts = db.messageDao().getLatest(conversationId, RECENT_RELATION_TEXTS)
            .asReversed()
            .filter { it.role == "user" }
            .map { com.rabbitc.aicompanion.core.relation.RelationDirective.parseAndStrip(it.content).first }
        val (updated, note) = RelationRules.apply(
            current, directive, RelationPolicy(locked = locked), recentUserTexts,
        )
        if (updated == current) return false
        commitRelation(fresh, current, updated, note)
        return true
    }

    /**
     * 回复落库后的后台任务：情绪落表 → 沉默判定 → 关系演化 → 滚动摘要。
     *
     * 转发背景那一轮只落正文：它不是「我」和当前角色之间发生的事。
     */
    private suspend fun afterReply(
        companion: CompanionEntity,
        conversationId: Long,
        skipBackgroundLearning: Boolean,
        rawReply: String,
        userInput: String = "",
    ) {
        android.util.Log.d(TAG, "原始回复(${rawReply.length}): ${rawReply.take(1500)}")
        // 一次解析，正文 / 关系 / 情绪都从这里取，不再各自扫一遍哨兵
        val reply = ChatReply.parse(rawReply)
        android.util.Log.d(
            TAG,
            "ChatReply: text=${reply.text.length} bubbles=${reply.bubbles().size} " +
                "images=${reply.images.size} files=${reply.files.size} " +
                "relation=${reply.relation} mood=${reply.mood} silent=${reply.silent}",
        )
        // 模型主动选择沉默已读：只落一条占位，不显示气泡，也不跑情绪 / 关系 / 记忆
        if (reply.silent) {
            // 沉默轮没有正式气泡：临时气泡（若有）连同生成态一起清空。
            _generation.value = GenerationState()
            _silenceActive.value = true
            insertSilencePlaceholder(conversationId, "")
            return
        }
        if (reply.displayText.isBlank() && reply.files.isEmpty()) {
            android.util.Log.e(TAG, "解析后正文为空，原始回复=${rawReply.take(1500)}")
        }
        // 注意：这里不清 streamBubbles。临时气泡要一直留在屏幕上，
        // 直到 persistReply 第一条正式消息落库后再撤掉，避免出现「空白空窗」。
        // 生成态的 generating/thinking 也保留到 persistReply 之后统一收尾。

        /** 挂在气泡下的情绪变化提示；空 = 这一轮没有明显变化。 */
        var moodHint = ""

        if (!skipBackgroundLearning) {
            val moodEnabled = db.appSettingsDao().getBool(
                ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD,
            )
            val silenceEnabled = db.appSettingsDao().getBool(
                ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE,
            )
            val now = System.currentTimeMillis()
            var events = db.moodEventDao().getByCompanion(companion.id)
            val profile = MoodProfile.from(companion.personalityJson)

            if (moodEnabled) {
                val state = MoodDynamics.at(events, profile, now)
                // 客户端评价兜底：用户明确伤害/道歉时直接记事件，不等模型自愿填协议
                // （实测 246 轮只中 1 次，导致沉默系统形同虚设）。命中则本轮只记这一条，
                // 跳过模型 directive，避免同一轮双重计入。
                val appraised = MoodDynamics.appraiseInput(state, userInput, profile, now)
                    ?.copy(companionId = companion.id)
                val directive = reply.mood
                val event = appraised ?: directive?.let { d ->
                    MoodDynamics.applyDirective(state, d, profile, now, events)
                        ?.copy(companionId = companion.id)
                }
                if (event != null) {
                    db.moodEventDao().insert(event)
                    events = events + event
                    val after = MoodDynamics.at(events, profile, now)
                    // 沉默判定：客户端评价命中时 synthesize 一个等价 directive；
                    // 否则用模型 directive。两者都为空时不会走到这里（event==null）。
                    val forSilence = directive ?: MoodDirective(
                        v = event.v, a = event.a, cause = event.cause, why = event.why,
                    )
                    moodHint = after.label
                    if (SilenceController.shouldStart(
                            after, forSilence, profile, companion.id, events, now, silenceEnabled,
                        )) {
                        db.moodEventDao().insert(
                            MoodDynamics.startSilence(
                                after, now, SilenceController.severity(after),
                            ).copy(companionId = companion.id),
                        )
                        insertSilencePlaceholder(conversationId, "她现在不想说话")
                        refreshMood(companion)
                        return
                    }
                }
            }
        }

        persistReply(companion, conversationId, reply, moodHint)
        if (skipBackgroundLearning) return

        applyRelationDirective(companion, conversationId, reply.relation)
        refreshMood(companion)

        // 单聊滚动摘要：每 10 轮溢出更新一次；开关关闭时跳过，失败静默，不打断聊天。
        if (db.appSettingsDao()
                .getBool(ChatSummarySettings.KEY_ENABLED, ChatSummarySettings.DEFAULT_ENABLED)
        ) {
            runCatching {
                withContext(Dispatchers.IO) {
                    SingleChatSummarizer.rollIfDue(db, resolver, companion, conversationId)
                }
            }
        }
    }

    /** 回到聊天页时补一次：如果关着 app 的这段时间刚好攒够轮数，打开就把摘要补上。 */
    fun maybeRollSummary() {
        val companion = activeCompanion.value ?: return
        val conversationId = selectedConversationId.value
        if (conversationId <= 0L) return
        viewModelScope.launch {
            val enabled = db.appSettingsDao()
                .getBool(ChatSummarySettings.KEY_ENABLED, ChatSummarySettings.DEFAULT_ENABLED)
            if (!enabled) return@launch
            runCatching {
                withContext(Dispatchers.IO) {
                    SingleChatSummarizer.rollIfDue(db, resolver, companion, conversationId)
                }
            }
        }
    }

    // ---------- 重试 ----------

    /** 重试：删除最后一条 assistant 回复后，重新用最后一条用户消息发起请求。 */
    fun retryLast() {
        if (_generation.value.generating) return
        val history = messages.value
        val lastUser = history.lastOrNull { it.role == "user" } ?: return
        val companion = activeCompanion.value ?: return
        sendJob = viewModelScope.launch {
            history.lastOrNull()?.takeIf { it.role == "assistant" }?.let { db.messageDao().deleteById(it.id) }
            _toolCallBubbles.value = emptyList()
            _generation.value = GenerationState(generating = true)
            try {
                refreshMood(companion)
                if (handleSilenceGate(companion, lastUser.content, lastUser.conversationId)) return@launch
                val endpoint = resolver.resolve(companion)
                val payload = buildPayload(
                    companion = companion,
                    conversationId = lastUser.conversationId,
                    userMsgId = lastUser.id,
                    input = lastUser.content,
                    imageUrls = imageUrlsFor(lastUser),
                )
                val reply = requestWithRegenerate(
                    lastUser.conversationId, endpoint,
                    withSearchPluginHint(payload, lastUser.content),
                    webSearch = false,
                ) ?: return@launch
                afterReply(
                    companion,
                    lastUser.conversationId,
                    skipBackgroundLearning = false,
                    rawReply = reply,
                    userInput = lastUser.content,
                )
                _generation.value = GenerationState()
            } catch (e: AiException) {
                if (e == AiException.Cancelled) {
                    _generation.value = GenerationState()
                } else {
                    android.util.Log.e(TAG, "重试失败(${e.javaClass.simpleName})", e)
                    publishFailureBubble(e, lastUser.conversationId)
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "重试失败(${e.javaClass.name})", e)
                publishFailureBubble(e, lastUser.conversationId)
            }
        }
    }

    /** 重试时把当前用户消息的附件重新编码；历史轮图片仍然只留 `[图片]`。 */
    private fun imageUrlsFor(message: MessageEntity): List<String> {
        val ids = message.attachmentIds.split(',').mapNotNull { it.trim().toLongOrNull() }
        val paths = attachments.value
        return ids.mapNotNull { id ->
            val path = paths[id] ?: return@mapNotNull null
            runCatching {
                val bytes = File(path).readBytes()
                "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes)
            }.getOrNull()
        }
    }

    // ---------- 消息操作 ----------

    /** 删掉单条消息：用于清理已经「糊掉」的回复，避免它继续带偏后面的文风。 */
    fun deleteMessage(message: MessageEntity) {
        if (message.id <= 0) return
        viewModelScope.launch { db.messageDao().deleteById(message.id) }
    }

    /** 多选批量删除：一次删掉勾选的消息，失败也不要逐条报错。 */
    fun deleteMessages(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { db.messageDao().deleteByIds(ids) }
    }

    /**
     * 清空错误。
     */
    fun clearError() {
        _generation.value = _generation.value.copy(error = "")
    }

    /** 停止生成。 */
    fun stop() {
        sendJob?.cancel()
        sendJob = null
        _generation.value = _generation.value.copy(generating = false)
    }

    companion object {
        private const val TAG = "AiSend"
        /** load_skill → invoke → 最终回复，再留一次参数错误的重试。 */
        private const val MAX_TOOL_ROUNDS = 4
        private const val MAX_SKILL_INJECT_CHARS = 3_000
        private const val MAX_TOOL_RESULT_CHARS = 6_000
        /** 判断升格表态 / 降格冷静期时回看的最近消息条数。 */
        private const val RECENT_RELATION_TEXTS = 10
        /**
         * 「我去查一下」「帮你搜搜」「我给你画个图」这种只表态不调用工具的短回复。
         * 覆盖查询类与生成类（画图/图表/表格/小网页）动词，命中后注入强提示再要一次 tool_calls。
         */
        private val PROMISE_PATTERN = Regex(
            "(我|那我|好|好的)?(帮(你|您))?(这就|马上|先)?(去|来|给你|帮你)?" +
                "(查|搜|找|画|做个?|生成|整(个|张)?|弄(个|张)?)" +
                "(一下|一查|一搜|搜搜|查查|查查看|一画|个图|张图|张卡片|个表格|个图|个网页|图|表格|图表)?(吧|哦|呢|嘛)?",
        )

        /**
         * 构造 ViewModelProvider.Factory。
         * 统一封装依赖注入入口。
         *
         * @param context 上下文
         * @param companionId 角色标识
         */
        fun factory(
            context: Context,
            companionId: Long = 0L,
        ) = object : androidx.lifecycle.ViewModelProvider.Factory {
            /**
             * 创建 ViewModel 实例并注入依赖。
             * 把数据库等共享依赖集中注入，避免各 ViewModel 自行获取。
             *
             * @param modelClass ViewModel 类型
             * @return T 类型结果
             */
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return ChatViewModel(
                    AppDatabase.get(context.applicationContext),
                    companionId,
                    context.applicationContext,
                ) as T
            }
        }
    }
}

/**
 * 读取插件结果里的「流程引导」协议。
 *
 * 有状态插件（猜拳 / 成语接龙）在中途误调 start/play 时，返回的不是故障而是
 * 「下一步该做什么」。这类结果不该在聊天里显示「插件调用失败」，也不该让模型
 * 把说明转述给用户；宿主把它转成下一轮强提示，直接纠正工具选择。
 * 普通插件不写 `flow_guide`，行为完全不变。
 */
internal fun ToolResult.flowGuide(): String? = runCatching {
    val obj = Json.parseToJsonElement(content).jsonObject
    if (obj["flow_guide"]?.jsonPrimitive?.booleanOrNull != true) return@runCatching null
    obj["guidance"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull()

/**
 * 记录一条工具调用灰字，按「工具名」去重。
 *
 * 同一工具在一轮里可能先失败、注入用法后重试成功；若用 `工具名|fail` / `工具名|ok`
 * 当 key，两条会并存，聊天里就同时冒出「工具调用失败」和「调用了插件」。
 * 这里统一用工具名当 key，后写入的（成功）覆盖先写入的（失败），
 * 于是重试成功后只显示成功那条——不会出现「成功了还留着第一次失败」。
 */
internal fun recordToolBubble(bubbles: MutableMap<String, String>, toolName: String, text: String) {
    bubbles[toolName] = text
}
