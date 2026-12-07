package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.WebSearchTrigger
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.ai.DocumentUploader
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import com.rabbitc.aicompanion.core.data.ProviderCatalog
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CallSessionEntity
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
import com.rabbitc.aicompanion.core.reply.ChatReply
import com.rabbitc.aicompanion.core.reply.ReplyFile
import com.rabbitc.aicompanion.core.relation.RelationRules
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.memory.MemoryExtractor
import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.forward.forwardSummarizer
import com.rabbitc.aicompanion.core.location.LocationRepository
import com.rabbitc.aicompanion.core.files.FileDoc
import com.rabbitc.aicompanion.core.files.FileTextExtractor
import com.rabbitc.aicompanion.core.files.PdfRasterizer
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.core.voice.CallCards
import com.rabbitc.aicompanion.core.voice.DeepSeekVoiceClient
import com.rabbitc.aicompanion.platform.ConversationNotifier
import com.rabbitc.aicompanion.core.soul.SoulAnalyzer
import com.rabbitc.aicompanion.core.soul.SoulUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64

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

    /** 当前会话消息流。 */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val messages: StateFlow<List<MessageEntity>> =
        combine(activeCompanion, selectedConversationId) { c, sel -> c to sel }
            .flatMapLatest { (_, sel) ->
                val convId = sel
                if (convId > 0) db.messageDao().observeByConversation(convId)
                else flowOf(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 附件 id → 本地文件路径，消息气泡靠它把「1 张图片」换成真图。 */
    val attachments: StateFlow<Map<Long, String>> =
        db.attachmentDao().observeAll()
            .map { list -> list.associate { it.id to it.localPath } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    data class GenerationState(
        val generating: Boolean = false,
        /** 模型正在输出思维链（思考模式）。 */
        val thinking: Boolean = false,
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
                    selectedConversationId.value =
                        if (id == null) 0L else db.conversationDao().getLatest(id)?.id ?: 0L
                    activeCompanion.value?.let { refreshMood(it) }
                }
        }
    }

    /** 从事件表惰性重算当前情绪；不写库、不跑衰减定时器。 */
    suspend fun refreshMood() {
        activeCompanion.value?.let { refreshMood(it) }
    }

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

    private suspend fun buildPendingImage(context: Context, uri: Uri): PendingAttachment? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "attachments").apply { mkdirs() }
                val dest = File(dir, "img_${System.currentTimeMillis()}.jpg")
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

    /** 通话里说「你帮我看看」：拍完照立即带着这句话发出去，不经过待发附件栏。 */
    fun sendPhoto(context: Context, uri: Uri, text: String) {
        viewModelScope.launch {
            val pending = withContext(Dispatchers.IO) { buildPendingImage(context, uri) }
            if (pending == null) {
                _generation.value = GenerationState(error = "照片读取失败，重新拍一次")
                return@launch
            }
            _pendingAttachments.value = _pendingAttachments.value + pending
            sendImpl(text, extraContext = "", skipBackgroundLearning = false)
        }
    }

    // ---------- 语音通话 ----------

    /** 系统引擎不依赖服务商；服务商引擎必须官方支持 ASR + TTS 才显示通话入口。 */
    suspend fun supportsVoiceCall(providerEngine: Boolean): Boolean {
        if (!providerEngine) return activeCompanion.value != null
        val companion = activeCompanion.value ?: return false
        val provider = if (companion.boundProviderId > 0) {
            db.aiProviderDao().getById(companion.boundProviderId)
        } else {
            db.aiProviderDao().getDefault()
        } ?: return false
        return ProviderCatalog.find(provider.name, provider.baseUrl)?.supportsVoiceCall == true
    }

    private suspend fun voiceEndpoint(): AiEndpointConfig {
        val companion = activeCompanion.value
            ?: throw AiException.BadRequest("请先创建一个角色")
        return resolver.resolve(companion)
    }

    suspend fun transcribeCall(file: File): Result<String> = runCatching {
        val endpoint = voiceEndpoint()
        DeepSeekVoiceClient.transcribe(endpoint.baseUrl, endpoint.apiKey, file)
    }

    suspend fun synthesizeCall(text: String, outFile: File): Result<File> = runCatching {
        val endpoint = voiceEndpoint()
        DeepSeekVoiceClient.synthesize(endpoint.baseUrl, endpoint.apiKey, text, outFile)
    }

    /** 挂断时落一条通话记录，并在聊天里插入可点击的通话卡片。 */
    suspend fun saveCallSession(
        startedAt: Long,
        transcript: String,
        turns: Int,
        photoCount: Int,
    ): Long {
        val companion = activeCompanion.value ?: return 0L
        val endedAt = System.currentTimeMillis()
        val id = db.callSessionDao().upsert(
            CallSessionEntity(
                companionId = companion.id,
                startedAt = startedAt,
                endedAt = endedAt,
                turns = turns,
                photoCount = photoCount,
                transcript = transcript,
            ),
        )
        val conversation = ensureConversation(companion)
        db.messageDao().upsert(
            MessageEntity(
                conversationId = conversation.id,
                role = "system",
                content = CallCards.encode(
                    id,
                    ((endedAt - startedAt) / 1000).toInt(),
                    turns,
                ),
            ),
        )
        db.conversationDao().touch(conversation.id)
        return id
    }

    /**
     * 从系统文件管理器选文件后接入。
     *
     * 和图片走**完全相同的生命周期**（拷贝到 `filesDir/attachments` → 登记 `attachments` 表 →
     * 消息用 `attachmentIds` 关联），只是多了一步「抽文本」：
     * - 文本 / docx / xlsx → 抽出纯文本，随当前这一轮发出去；
     * - PDF → 逐页渲染成 JPEG（最多 10 页），正文给一句说明，内容靠视觉通道。
     *
     * 抽出来的正文**只进当前轮**，历史里只留 `[文件: 名字]` 占位（见 [DshContext]）。
     */
    fun addFileAttachment(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val name = queryDisplayName(context, uri)
                if (!FileTextExtractor.isSupported(name)) {
                    _generation.value = _generation.value.copy(error = "这个格式还不支持：只认文本 / Word(.docx) / Excel(.xlsx) / PDF")
                    return@launch
                }
                // 每个文件单独一个子目录，文件名保持原样：历史占位要显示「[文件: 报告.pdf]」，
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

    fun removePendingAttachment(attachmentId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = _pendingAttachments.value.firstOrNull { it.attachmentId == attachmentId } ?: return@launch
            File(item.localPath).delete()
            db.attachmentDao().delete(attachmentId)
            _pendingAttachments.value = _pendingAttachments.value.filterNot { it.attachmentId == attachmentId }
        }
    }

    // ---------- 发送 ----------

    fun send(input: String) {
        sendImpl(input, extraContext = "", skipBackgroundLearning = false)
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
                    isGroup = source.type == ConversationEntity.TYPE_GROUP,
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

    private fun sendImpl(input: String, extraContext: String, skipBackgroundLearning: Boolean) {
        val companion = activeCompanion.value ?: run {
            _generation.value = GenerationState(error = "请先创建一个角色")
            return
        }
        val pendingImages = _pendingAttachments.value
        if ((input.trim().isEmpty() && pendingImages.isEmpty()) || _generation.value.generating) return
        sendJob = viewModelScope.launch {
            _generation.value = GenerationState(generating = true)
            try {
                val conversation = ensureConversation(companion)
                val userMessage = MessageEntity(
                    conversationId = conversation.id,
                    role = "user",
                    content = input.trim(),
                    attachmentIds = pendingImages.joinToString(",") { it.attachmentId.toString() },
                    // 转发那一轮的消息不参与记忆抽取（文档 §3.2 防护第二条）
                    analyzed = skipBackgroundLearning,
                )
                val userMsgId = db.messageDao().upsert(userMessage)
                pendingImages.forEach { p ->
                    db.attachmentDao().getById(p.attachmentId)?.let {
                        db.attachmentDao().upsert(it.copy(messageId = userMsgId))
                    }
                }
                _pendingAttachments.value = emptyList()
                db.conversationDao().touch(conversation.id)

                // 沉默是本地状态机，不调用 API；沉默期间也不显示「正在输入」
                refreshMood(companion)
                if (handleSilenceGate(companion, input.trim(), conversation.id)) return@launch

                val endpoint = resolver.resolve(companion)
                val payload = buildPayload(
                    companion = companion,
                    conversationId = conversation.id,
                    userMsgId = userMsgId,
                    input = input.trim(),
                    // 图片和 PDF 页图都走视觉通道：一个附件可能带多张
                    imageUrls = pendingImages.flatMap { it.dataUrls },
                    files = pendingImages.mapNotNull { it.doc },
                    extraContext = extraContext,
                )

                android.util.Log.d(
                    TAG,
                    "发送请求: model=${endpoint.model} streaming=${endpoint.streaming} " +
                        "webSearch=${endpoint.supportsWebSearch} fileParsing=${endpoint.supportsFileParsing} " +
                        "messages=${payload.size}",
                )
                val trigger = WebSearchTrigger.matches(input)
                val webSearch = endpoint.supportsWebSearch && trigger
                android.util.Log.d(
                    TAG,
                    "联网判定: supports=${endpoint.supportsWebSearch} trigger=$trigger webSearch=$webSearch " +
                        "input=${input.take(80)}",
                )
                if (trigger && !endpoint.supportsWebSearch) {
                    appContext?.let {
                        android.widget.Toast.makeText(
                            it,
                            "这条消息想联网，但当前 AI 服务没开「支持联网搜索」",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                val reply = requestReply(conversation.id, endpoint, payload, webSearch)
                afterReply(companion, skipBackgroundLearning, reply)
                _generation.value = GenerationState()
            } catch (e: AiException) {
                if (e != AiException.Cancelled) android.util.Log.e(TAG, "发送失败(${e.javaClass.simpleName})", e)
                _generation.value =
                    if (e == AiException.Cancelled) GenerationState()
                    else GenerationState(error = e.message ?: "未知错误")
            } catch (e: Exception) {
                android.util.Log.e(TAG, "发送失败(${e.javaClass.name})", e)
                _generation.value = GenerationState(error = "发送失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /**
     * DSH 口径的上下文：
     * 稳定 system + 完整 turn 历史 + 动态上下文快照 + 当前 user（仅当前轮带图片 / 文件正文）。
     * 历史里的图片留 `[图片]`、文件留 `[文件: 名字]`，避免每次重发整段 base64 或整篇正文。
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
        // 低可信度记忆不写进提示词：宁可少记一条，也不要让模型把猜测当事实
        val memories = db.memoryDao().getEnabled(companion.id, MemoryExtractor.MIN_CONFIDENCE)
        val insights = if (db.appSettingsDao().getBool("soul_enabled", true)) {
            db.soulInsightDao().getEnabled(companion.id)
        } else emptyList()
        val history = db.messageDao()
            .getLatest(conversationId, DshContext.HISTORY_FETCH_LIMIT)
            .asReversed()
        val current = db.messageDao().getById(userMsgId)
            ?: MessageEntity(
                id = userMsgId,
                conversationId = conversationId,
                role = "user",
                content = input,
            )
        val userGender = UserPrefs.gender(appContext)
        val moodEnabled = db.appSettingsDao().getBool(
            ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD,
        )
        val hints = attachmentHints(history + current)
        return DshContext.assemble(
            companion = companion,
            memories = memories,
            insights = insights,
            relationLocked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false),
            userGender = userGender,
            // 角色叫我的昵称。只进动态快照，改一次不会打穿缓存前缀
            userNickname = UserPrefs.nickname(appContext),
            // 位置只读缓存：发送消息时不阻塞等定位；开关关闭 / 超过 24 小时自动为空
            userLocation = appContext?.let { LocationRepository.cachedDescription(it) }.orEmpty(),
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
        ).messages
    }

    private data class AttachmentHints(
        val labels: Map<Long, String>,
        val fileIds: Map<Long, String>,
    )

    /**
     * 附件 id → 历史占位文字（`[图片]` / `[文件: 名字]`）与服务商 file_id。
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
                "[文件: ${File(a.localPath).name}]"
            }
        }
        val fileIds = rows.filter { it.remoteFileId.isNotBlank() }
            .associate { it.id to it.remoteFileId }
        return AttachmentHints(labels, fileIds)
    }

    /**
     * 发一次聊天请求。
     *
     * JSON Output 把非 JSON 内容替换成空格时，content 可能只剩空白（DeepSeek 文档明确提过）。
     * 这种情况下关闭 `response_format` 再试一次，仍按 JSON prompt / 解析器兜底，避免直接报「未返回内容」。
     */
    private suspend fun requestReply(
        conversationId: Long,
        endpoint: AiEndpointConfig,
        payload: List<ChatMessage>,
        webSearch: Boolean,
    ): String {
        val requestPayload = if (webSearch) withWebSearchHint(payload) else payload
        var raw = if (endpoint.streaming) {
            streamReply(conversationId, endpoint, requestPayload, jsonOutput = true, webSearch = webSearch)
        } else {
            client.completeChat(
                endpoint, requestPayload, allowTools = true, jsonOutput = true, webSearch = webSearch,
            )
        }
        val parsed = ChatReply.parse(raw)
        if (!endpoint.isLocal && !webSearch && !parsed.silent &&
            parsed.displayText.isBlank() && parsed.files.isEmpty()
        ) {
            android.util.Log.w(TAG, "模型返回空内容，关闭 response_format 重试一次；raw=${raw.take(400)}")
            raw = if (endpoint.streaming) {
                streamReply(conversationId, endpoint, requestPayload, jsonOutput = false, webSearch = webSearch)
            } else {
                client.completeChat(
                    endpoint, requestPayload, allowTools = true, jsonOutput = false, webSearch = webSearch,
                )
            }
        }
        return raw
    }

    /** 在最后一条用户消息末尾加一句系统提示，确保模型真的调用联网工具，而不是回答「不能联网」。 */
    private fun withWebSearchHint(payload: List<ChatMessage>): List<ChatMessage> {
        val index = payload.indexOfLast { it.role == "user" }
        if (index < 0) return payload
        val current = payload[index]
        val hint = "\n\n[系统提示：用户已明确要求联网搜索，请调用联网搜索工具获取最新信息；不要回答无法联网。]"
        return payload.toMutableList().also {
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
                    // 不再渲染流式临时气泡，这里只更新「思考中」状态
                    _generation.value = _generation.value.copy(thinking = false)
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

    /** 一次调用拆出的两条气泡：第一条立刻落，第二条隔 0.6–1.2 秒再落。 */
    private suspend fun persistReply(
        conversationId: Long,
        reply: ChatReply,
        moodHint: String = "",
    ) {
        val splitEnabled = db.appSettingsDao().getBool(
            ProactivePolicy.KEY_SPLIT_ENABLED, ProactivePolicy.DEFAULT_SPLIT,
        )
        val parts = if (splitEnabled && reply.second.isNotBlank()) {
            listOf(reply.displayText, reply.second.take(40))
        } else {
            listOf(reply.displayText)
        }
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

        // 用户已经退出这个会话时，消息算未读并给一条系统通知；还在聊天页就不打扰。
        val companion = activeCompanion.value
        if (companion != null && !ConversationPresence.isShowingSingle(companion.id)) {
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

        if (parts.size > 1) {
            delay(900)
            db.messageDao().upsert(
                MessageEntity(conversationId = conversationId, role = "assistant", content = parts[1]),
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
    /** @return 本轮关系是否真的变了；记忆画像拿它当「重要轮次」信号。 */
    private suspend fun applyRelationDirective(
        companion: CompanionEntity,
        directive: RelationDirective?,
    ): Boolean {
        val fresh = db.companionDao().getById(companion.id) ?: return false
        val current = RelationCodec.read(fresh.personalityJson)
        val locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false)
        val (updated, note) = RelationRules.apply(current, directive, RelationPolicy(locked = locked))
        if (updated == current) return false
        commitRelation(fresh, current, updated, note)
        return true
    }

    /**
     * 回复落库后的后台任务：情绪落表 → 沉默判定 → 关系演化 → 记忆提取。
     *
     * 转发背景那一轮只落正文：它不是「我」和当前角色之间发生的事。
     */
    private suspend fun afterReply(
        companion: CompanionEntity,
        skipBackgroundLearning: Boolean,
        rawReply: String,
    ) {
        val conversationId = selectedConversationId.value
        android.util.Log.d(TAG, "原始回复(${rawReply.length}): ${rawReply.take(1500)}")
        // 一次解析，正文 / 关系 / 情绪都从这里取，不再各自扫一遍哨兵
        val reply = ChatReply.parse(rawReply)
        android.util.Log.d(
            TAG,
            "ChatReply: text=${reply.text.length} second=${reply.second.length} " +
                "images=${reply.images.size} files=${reply.files.size} " +
                "relation=${reply.relation} mood=${reply.mood} silent=${reply.silent}",
        )
        // 模型主动选择沉默已读：只落一条占位，不显示气泡，也不跑情绪 / 关系 / 记忆
        if (reply.silent) {
            _generation.value = GenerationState()
            _silenceActive.value = true
            insertSilencePlaceholder(conversationId, "")
            return
        }
        if (reply.displayText.isBlank() && reply.files.isEmpty()) {
            android.util.Log.e(TAG, "解析后正文为空，原始回复=${rawReply.take(1500)}")
        } else {
            // 正文已经在手，先收掉 id=-1 的流式临时气泡；
            // 否则落库后的正式气泡会和它同时显示，出现两条一模一样的消息。
            _generation.value = GenerationState()
        }

        /** 这一轮是否记录了情绪事件（|Δv| ≥ 0.15），记忆画像用它当重要信号。 */
        var moodChanged = false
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
                val directive = reply.mood
                if (directive != null) {
                    val state = MoodDynamics.at(events, profile, now)
                    val event = MoodDynamics
                        .applyDirective(state, directive, profile, now, events)
                        ?.copy(companionId = companion.id)
                    if (event != null) {
                        db.moodEventDao().insert(event)
                        events = events + event
                        moodChanged = true
                        val after = MoodDynamics.at(events, profile, now)
                        val dv = after.v - state.v
                        moodHint = if (dv >= 0.05 || dv <= -0.05) {
                            "情绪 ${if (dv > 0) "+" else ""}${String.format("%.1f", dv)} · ${after.label}"
                        } else {
                            "情绪：${after.label}"
                        }
                        if (SilenceController.shouldStart(
                                after, directive, profile, companion.id, events, now, silenceEnabled,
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
        }

        persistReply(conversationId, reply, moodHint)
        if (skipBackgroundLearning) return

        val relationChanged = applyRelationDirective(companion, reply.relation)
        refreshMood(companion)

        // 自动记忆提取
        val newMemories = mutableListOf<String>()
        if (db.appSettingsDao().getBool("auto_memory_learn", true)) {
            runCatching {
                val endpoint = resolver.resolve(companion)
                val recent = db.messageDao().getLatest(conversationId, 10).asReversed()
                    .filter { MoodDirective.silenceNote(it.content) == null }
                val candidates = withContext(Dispatchers.IO) { MemoryExtractor.extract(endpoint, recent) }
                val taken = db.memoryDao().getByCompanion(companion.id)
                    .map { it.content }
                    .toMutableList()
                candidates.filter { it.content.isNotBlank() }.forEach { c ->
                    val content = c.content.take(200)
                    if (taken.any { similarMemory(it, content) }) return@forEach
                    taken += content
                    newMemories += content
                    db.memoryDao().upsert(
                        MemoryEntity(
                            companionId = companion.id,
                            content = content,
                            category = c.category,
                            confidence = c.confidence.coerceIn(0.0, 1.0),
                            sourceMessageId = c.sourceMessageId,
                            confirmed = false,
                            enabled = false,
                        ),
                    )
                }
            }
        }

        // 记忆画像：重要轮次后增量更新。跑在 AUX 通道且内部限频；失败静默，不影响聊天。
        runCatching {
            val recent = db.messageDao()
                .getLatest(conversationId, SoulAnalyzer.INCREMENTAL_MESSAGE_LIMIT)
                .asReversed()
                .filter { MoodDirective.silenceNote(it.content) == null }
            withContext(Dispatchers.IO) {
                SoulUpdater.onReply(
                    db = db,
                    companion = companion,
                    recentMessages = recent,
                    newMemories = newMemories,
                    relationChanged = relationChanged,
                    moodChanged = moodChanged,
                )
            }
        }
    }

    /**
     * 两条记忆是不是同一个意思：按字符二元组做 Jaccard 相似度，
     * 中文里「用户累的时候会弹吉他放松」和「用户疲惫时会弹吉他放松」会落到 0.6 以上。
     */
    private fun similarMemory(a: String, b: String): Boolean {
        val sa = a.filterNot { it.isWhitespace() }
        val sb = b.filterNot { it.isWhitespace() }
        if (sa == sb) return true
        if (sa.length < 2 || sb.length < 2) return false
        val ga = sa.windowed(2).toSet()
        val gb = sb.windowed(2).toSet()
        val inter = ga.count { it in gb }
        val union = ga.size + gb.size - inter
        return union > 0 && inter.toDouble() / union >= 0.55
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
                val trigger = WebSearchTrigger.matches(lastUser.content)
                val webSearch = endpoint.supportsWebSearch && trigger
                android.util.Log.d(
                    TAG,
                    "重试联网判定: supports=${endpoint.supportsWebSearch} trigger=$trigger webSearch=$webSearch",
                )
                val reply = requestReply(lastUser.conversationId, endpoint, payload, webSearch)
                afterReply(companion, skipBackgroundLearning = false, rawReply = reply)
                _generation.value = GenerationState()
            } catch (e: AiException) {
                _generation.value =
                    if (e == AiException.Cancelled) GenerationState()
                    else GenerationState(error = e.message ?: "未知错误")
            } catch (e: Exception) {
                android.util.Log.e(TAG, "重试失败(${e.javaClass.name})", e)
                _generation.value = GenerationState(error = "重试失败：${e.message ?: e.javaClass.simpleName}")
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

    fun toggleFavorite(message: MessageEntity) {
        viewModelScope.launch { db.messageDao().setFavorite(message.id, !message.favorite) }
    }

    /** 标记记忆：把该消息内容生成一条候选长期记忆（待确认）。 */
    fun markAsMemory(message: MessageEntity) {
        val companion = activeCompanion.value ?: return
        viewModelScope.launch {
            db.memoryDao().upsert(
                MemoryEntity(
                    companionId = companion.id,
                    content = message.content.take(200),
                    category = "其他",
                    confidence = 0.9,
                    sourceMessageId = message.id,
                    confirmed = false,
                    enabled = false,
                ),
            )
        }
    }

    /** 触发记忆画像分析。 */
    fun analyzeSoul(onResult: (String) -> Unit) {
        val companion = activeCompanion.value ?: return
        viewModelScope.launch {
            runCatching {
                if (!db.appSettingsDao().getBool("soul_enabled", true)) {
                    onResult("画像分析已关闭")
                    return@launch
                }
                val endpoint = resolver.resolve(companion)
                val conversationId = selectedConversationId.value
                val recent = db.messageDao().getLatest(conversationId, 80).asReversed()
                    .filter { MoodDirective.silenceNote(it.content) == null }
                val raw = withContext(Dispatchers.IO) { SoulAnalyzer.analyze(endpoint, recent) }
                if (raw.isEmpty()) {
                    onResult("对话内容还不足，多聊聊再分析吧")
                    return@launch
                }
                val validIds = recent.map { it.id }.toSet()
                val existing = db.soulInsightDao().getByCompanion(companion.id)
                raw.forEach { r ->
                    val evidence = r.evidence.filter { it in validIds }
                    val match = existing.firstOrNull { it.dimension == r.dimension }
                    if (match == null) {
                        db.soulInsightDao().upsert(
                            com.rabbitc.aicompanion.core.data.db.SoulInsightEntity(
                                companionId = companion.id,
                                dimension = r.dimension,
                                description = r.description,
                                evidenceMessageIds = "[" + evidence.joinToString(",") + "]",
                                evidenceCount = evidence.size,
                                confidence = r.confidence.coerceIn(0.0, 1.0),
                                version = 1,
                                enabled = true,
                            ),
                        )
                    } else if (match.description != r.description) {
                        db.insightHistoryDao().insert(
                            com.rabbitc.aicompanion.core.data.db.InsightHistoryEntity(
                                insightId = match.id,
                                version = match.version,
                                description = match.description,
                                confidence = match.confidence,
                            ),
                        )
                        db.soulInsightDao().upsert(
                            match.copy(
                                description = r.description,
                                evidenceMessageIds = "[" + evidence.joinToString(",") + "]",
                                evidenceCount = evidence.size,
                                confidence = r.confidence.coerceIn(0.0, 1.0),
                                version = match.version + 1,
                                enabled = true,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
                onResult("画像已更新（${raw.size} 个维度）")
            }.onFailure { onResult("分析失败：${it.message}") }
        }
    }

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

        fun factory(
            context: Context,
            companionId: Long = 0L,
        ) = object : androidx.lifecycle.ViewModelProvider.Factory {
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
