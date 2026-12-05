package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.data.db.getInt
import com.rabbitc.aicompanion.core.data.db.setInt
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.relation.RelationRules
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.memory.MemoryExtractor
import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.soul.SoulAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    initialConversationId: Long = 0L,
    /** 只用于读本地 UI 偏好（用户性别）；测试可不传。 */
    private val appContext: Context? = null,
) : ViewModel() {

    private val resolver = AiServiceResolver(db)
    private val client = OpenAiCompatibleClient()

    /** 当前选中的角色 id，0 表示第一个角色。 */
    val selectedCompanionId = MutableStateFlow(initialCompanionId)

    /** 当前选中的会话 id，0 表示最新会话。 */
    private val selectedConversationId = MutableStateFlow(initialConversationId)

    val companions: StateFlow<List<CompanionEntity>> =
        db.companionDao().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeCompanion: StateFlow<CompanionEntity?> =
        combine(companions, selectedCompanionId) { list, sel ->
            list.firstOrNull { it.id == sel } ?: list.firstOrNull()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** 当前角色的会话列表。 */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val conversations: StateFlow<List<ConversationEntity>> =
        activeCompanion.flatMapLatest { c ->
            if (c == null) flowOf(emptyList()) else db.conversationDao().observeByCompanion(c.id)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
        val streamingText: String = "",
        /** 模型正在输出思维链（思考模式）。 */
        val thinking: Boolean = false,
        val error: String = "",
    )

    private val _generation = MutableStateFlow(GenerationState())
    val generation: StateFlow<GenerationState> = _generation

    /** 待发送的图片附件。 */
    data class PendingAttachment(val attachmentId: Long, val localPath: String, val dataUrl: String)

    private val _pendingAttachments = MutableStateFlow<List<PendingAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<PendingAttachment>> = _pendingAttachments

    private var sendJob: Job? = null

    init {
        viewModelScope.launch {
            companions.collect { list ->
                if (list.isNotEmpty() && selectedCompanionId.value == 0L) {
                    selectedCompanionId.value = list.first().id
                    // 默认定位到最新会话
                    val latest = db.conversationDao().getLatest(list.first().id)
                    selectedConversationId.value = latest?.id ?: 0L
                }
            }
        }
    }

    fun selectCompanion(id: Long) {
        selectedCompanionId.value = id
        viewModelScope.launch {
            val latest = db.conversationDao().getLatest(id)
            selectedConversationId.value = latest?.id ?: 0L
        }
    }

    fun switchConversation(conversationId: Long) {
        selectedConversationId.value = conversationId
    }

    /** 新建会话（发送首条消息时落地）。 */
    fun newConversation() {
        selectedConversationId.value = 0L
    }

    fun deleteConversation(conversationId: Long) {
        viewModelScope.launch {
            db.messageDao().deleteByConversation(conversationId)
            db.conversationDao().delete(conversationId)
            if (selectedConversationId.value == conversationId) selectedConversationId.value = 0L
        }
    }

    private suspend fun ensureConversation(companion: CompanionEntity): ConversationEntity {
        val selected = selectedConversationId.value
        if (selected > 0) {
            db.conversationDao().getById(selected)?.let { return it }
        }
        val created = ConversationEntity(companionId = companion.id, title = "与${companion.name}的对话")
        val id = db.conversationDao().upsert(created)
        selectedConversationId.value = id
        return db.conversationDao().getById(id) ?: created.copy(id = id)
    }

    // ---------- 图片附件 ----------

    /** 从系统相册选择后接入：拷贝到应用私有目录并登记附件元数据。 */
    fun addImageAttachment(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "attachments").apply { mkdirs() }
                val dest = File(dir, "img_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                } ?: return@launch
                val id = db.attachmentDao().upsert(
                    AttachmentEntity(localPath = dest.absolutePath, mimeType = "image/jpeg", sizeBytes = dest.length()),
                )
                val dataUrl = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(dest.readBytes())
                _pendingAttachments.value = _pendingAttachments.value + PendingAttachment(id, dest.absolutePath, dataUrl)
            }
        }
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
                )
                val userMsgId = db.messageDao().upsert(userMessage)
                pendingImages.forEach { p ->
                    db.attachmentDao().getById(p.attachmentId)?.let {
                        db.attachmentDao().upsert(it.copy(messageId = userMsgId))
                    }
                }
                _pendingAttachments.value = emptyList()
                db.conversationDao().touch(conversation.id)

                val endpoint = resolver.resolve(companion)
                val payload = buildPayload(companion, conversation.id, userMsgId, input.trim(), pendingImages.map { it.dataUrl })

                if (endpoint.streaming) {
                    streamReply(conversation.id, endpoint, payload)
                } else {
                    val reply = client.completeChat(endpoint, payload)
                    persistReply(conversation.id, reply)
                    _generation.value = GenerationState()
                }
                afterReply(companion)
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
     * 稳定 system + 完整 turn 历史 + 动态上下文快照 + 当前 user（仅当前轮带图片）。
     * 历史图片只留 `[图片]`，避免每次重发整段 base64。
     */
    private suspend fun buildPayload(
        companion: CompanionEntity,
        conversationId: Long,
        userMsgId: Long,
        input: String,
        imageUrls: List<String>,
    ): List<ChatMessage> {
        val memories = db.memoryDao().getEnabled(companion.id)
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
        val userGender = appContext
            ?.getSharedPreferences("local_ui", Context.MODE_PRIVATE)
            ?.getString("user_gender", "")
            .orEmpty()
        return DshContext.assemble(
            companion = companion,
            memories = memories,
            insights = insights,
            relationLocked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false),
            userGender = userGender,
            history = history,
            current = current,
            currentImages = imageUrls,
        ).messages
    }

    private suspend fun streamReply(
        conversationId: Long,
        endpoint: AiEndpointConfig,
        payload: List<ChatMessage>,
    ) {
        client.streamChat(endpoint, payload).collect { event ->
            when (event) {
                is OpenAiCompatibleClient.StreamEvent.Delta -> {
                    _generation.value = _generation.value.copy(
                        streamingText = _generation.value.streamingText + event.text,
                        thinking = false,
                    )
                }
                is OpenAiCompatibleClient.StreamEvent.ReasoningDelta -> {
                    _generation.value = _generation.value.copy(thinking = true)
                }
                is OpenAiCompatibleClient.StreamEvent.Completed -> {
                    persistReply(conversationId, event.fullText.ifBlank { _generation.value.streamingText })
                    _generation.value = GenerationState()
                }
            }
        }
    }

    private suspend fun persistReply(conversationId: Long, content: String) {
        if (content.isBlank()) {
            _generation.value = GenerationState(error = "AI 未返回内容")
            return
        }
        db.messageDao().upsert(
            MessageEntity(conversationId = conversationId, role = "assistant", content = content),
        )
        db.conversationDao().touch(conversationId)
    }

    /**
     * 把模型最后一条回复里的 `<<REL:...>>` 表态落到实处。
     *
     * 三条硬约束都在 [RelationRules.apply] 里（已单测钉死）：
     * 用户锁定了关系就一点不改；改类型必须给理由；好感度一次最多 ±5。
     */
    private suspend fun applyRelationDirective(companion: CompanionEntity) {
        val conversationId = selectedConversationId.value
        val last = db.messageDao().getLatest(conversationId, 1).lastOrNull() ?: return
        if (last.role != "assistant") return
        val (_, directive) = RelationDirective.parseAndStrip(last.content)

        val fresh = db.companionDao().getById(companion.id) ?: return
        val current = RelationCodec.read(fresh.personalityJson)
        val locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false)
        val (updated, note) = RelationRules.apply(current, directive, RelationPolicy(locked = locked))
        if (updated == current) return

        // 同步维护旧的 relationshipStage：还有别的地方（卡片副标题、分享包）在读它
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
        // 记一笔，给「从认识到现在」的曲线用。只记数值变化，改称谓本身不进曲线。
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

    /** 回复落库后的后台任务：关系演化 + 记忆提取。 */
    private suspend fun afterReply(companion: CompanionEntity) {
        // 关系演化：模型在回复里用 <<REL:...>> 表态，这里解析并落库。
        // 旧版是「按消息条数把 relationshipStage 往上推」，现在改成好感度数值——
        // 注意群聊不参与（见 GroupChatEngine 的说明：群里的灌水不该推高私聊亲密度）。
        applyRelationDirective(companion)

        // 自动记忆提取
        if (db.appSettingsDao().getBool("auto_memory_learn", true)) {
            runCatching {
                val endpoint = resolver.resolve(companion)
                val conversationId = selectedConversationId.value
                val recent = db.messageDao().getLatest(conversationId, 10).asReversed()
                val candidates = withContext(Dispatchers.IO) { MemoryExtractor.extract(endpoint, recent) }
                // 已存在的记忆 + 本次新收下的记忆都作为去重依据（模型常把同一条意思换个说法）
                val taken = db.memoryDao().getByCompanion(companion.id)
                    .map { it.content }
                    .toMutableList()
                candidates.filter { it.content.isNotBlank() }.forEach { c ->
                    val content = c.content.take(200)
                    if (taken.any { similarMemory(it, content) }) return@forEach
                    taken += content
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
                val endpoint = resolver.resolve(companion)
                val payload = buildPayload(
                    companion = companion,
                    conversationId = lastUser.conversationId,
                    userMsgId = lastUser.id,
                    input = lastUser.content,
                    imageUrls = imageUrlsFor(lastUser),
                )
                if (endpoint.streaming) {
                    streamReply(lastUser.conversationId, endpoint, payload)
                } else {
                    val reply = client.completeChat(endpoint, payload)
                    persistReply(lastUser.conversationId, reply)
                    _generation.value = GenerationState()
                }
                afterReply(companion)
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

    /** 触发灵魂画像分析。 */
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
            conversationId: Long = 0L,
        ) = object : androidx.lifecycle.ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return ChatViewModel(
                    AppDatabase.get(context.applicationContext),
                    companionId,
                    conversationId,
                    context.applicationContext,
                ) as T
            }
        }
    }
}
