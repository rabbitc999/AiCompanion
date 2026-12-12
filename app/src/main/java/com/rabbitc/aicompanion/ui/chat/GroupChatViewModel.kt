package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.MessagePaging
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.QuoteSnapshot
import com.rabbitc.aicompanion.core.reply.DsmlToolCall
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import com.rabbitc.aicompanion.core.group.GroupBudget
import com.rabbitc.aicompanion.core.group.GroupChatEngine
import com.rabbitc.aicompanion.core.group.GroupEvent
import com.rabbitc.aicompanion.core.group.GroupRun
import com.rabbitc.aicompanion.core.group.MentionParser
import com.rabbitc.aicompanion.core.group.Speaker
import com.rabbitc.aicompanion.core.group.StopReason
import com.rabbitc.aicompanion.core.plugin.PluginManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 群聊页的 ViewModel。
 *
 * **不复用** [ChatViewModel]：那个的状态假设是「一问一答」，群聊是一问多答，硬改会把单聊搞坏
 * （AGENTS.md §11.13）。这里只共用 Repository / DAO。
 */
class GroupChatViewModel(
    private val db: AppDatabase,
    private val conversationId: Long,
    private val pluginManager: PluginManager? = null,
) : ViewModel() {

    private val engine = com.rabbitc.aicompanion.core.group.GroupEngines.create(db, pluginManager = pluginManager)

    private val _conversation = MutableStateFlow<ConversationEntity?>(null)

    /** 会话本身没有 observe 单条：初始化拉一次，群设置/世界观改完在 [updateSetting] 里刷新。 */
    val conversation: StateFlow<ConversationEntity?> = _conversation.asStateFlow()

    init {
        viewModelScope.launch { _conversation.value = db.conversationDao().getById(conversationId) }
    }

    /**
     * 群聊工具气泡：临时消息，不写库、不进 prompt，只跟本轮回复一起出现。
     * 和单聊不同，群聊的调用者是成员，所以用 role=system 走居中样式。
     */
    private val _toolBubbles = MutableStateFlow<List<MessageEntity>>(emptyList())

    /** 与单聊一致：旧库里残留的 DSML 标记和裸工具意图不在气泡里露出来。 */
    private fun cleanSaved(message: MessageEntity): MessageEntity? {
        if (message.role != "assistant") return message
        if (DsmlToolCall.isToolIntentOnly(message.content)) return null
        if (!DsmlToolCall.contains(message.content)) return message
        val cleaned = DsmlToolCall.strip(message.content)
        return if (cleaned.isBlank()) null else message.copy(content = cleaned)
    }

    /** 懒加载窗口：首屏 20 条，上滑到顶再往前翻 30 条；只影响展示，不影响上下文。 */
    private val _visibleLimit = MutableStateFlow(MessagePaging.INITIAL_LIMIT)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val messages: StateFlow<List<MessageEntity>> =
        // limit 是 query 参数：窗口变化时 flatMapLatest 取消旧订阅、用新 limit 重新查。
        _visibleLimit.flatMapLatest { limit ->
            combine(db.messageDao().observeWindow(conversationId, limit), _toolBubbles) { saved, bubbles ->
                saved.mapNotNull(::cleanSaved) + bubbles
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * 上面还有没有更早消息。群聊 ViewModel 与会话一一对应，不需要重置窗口。
     *
     * 与单聊同理用 [SharingStarted.Eagerly]：界面只读 value、不会 collect，
     * WhileSubscribed 会让 COUNT 查询不启动、value 恒为 false，上滑翻页就失效。
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val hasMore: StateFlow<Boolean> =
        combine(db.messageDao().observeCount(conversationId), _visibleLimit) { total, limit ->
            MessagePaging.hasMore(total, limit)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun loadOlder() {
        _visibleLimit.value = MessagePaging.nextLimit(_visibleLimit.value)
    }

    val members: StateFlow<List<GroupMemberEntity>> =
        db.groupMemberDao().observeByConversation(conversationId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCompanions: StateFlow<List<CompanionEntity>> =
        db.companionDao().observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 群聊页的瞬时状态：谁在打字、谁在流式、当前在第几条、错误。 */
    data class State(
        /** 成员 id → 「正在输入…」 */
        val thinking: Map<Long, String> = emptyMap(),
        /** 正在流式刷新的那个人（同一时刻只允许一个）。 */
        val streamingId: Long = 0L,
        val streamingText: String = "",
        val streamingName: String = "",
        val running: Boolean = false,
        val turns: Int = 0,
        val lastStop: StopReason? = null,
        val error: String = "",
        /** 本回合从第几条机器人发言开始数（人类说话后清零）。 */
        val turnBase: Int = 0,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var job: Job? = null

    /** 邀请一位角色进群（群设置以外的小入口用）。 */
    suspend fun addMember(companion: CompanionEntity) {
        val existing = db.groupMemberDao().getByConversation(conversationId)
        if (existing.any { it.companionId == companion.id }) return
        db.groupMemberDao().upsert(
            GroupMemberEntity(
                conversationId = conversationId,
                companionId = companion.id,
                role = GroupRole.MEMBER,
                stance = "",
                sortOrder = existing.size,
            ),
        )
    }

    /**
     * 重新读一次会话行。
     *
     * 群名 / 世界观 / 群头像可能在设置页或群设置里被改过，那边写的是库不是这个 VM，
     * 所以回到群聊页时要主动刷一次，否则标题栏还是旧名字。
     */
    fun reload() {
        viewModelScope.launch { _conversation.value = db.conversationDao().getById(conversationId) }
    }

    /** 从系统相册选一张图 → 拷进 filesDir 并登记附件，返回附件 id（失败返回 0）。 */
    suspend fun addImage(context: Context, uri: android.net.Uri): Long = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "attachments").apply { mkdirs() }
            // 多选图片会连续落库，毫秒时间戳可能撞名，带 UUID 才安全。
            val dest = File(dir, "grp_${System.currentTimeMillis()}_${UUID.randomUUID()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            } ?: return@runCatching 0L
            db.attachmentDao().upsert(
                AttachmentEntity(localPath = dest.absolutePath, mimeType = "image/jpeg", sizeBytes = dest.length()),
            )
        }.getOrDefault(0L)
    }

    /**
     * 本群累计的模型调用用量（跨轮次）。
     *
     * 预算闸只管得住「一轮」，管不住「用户连发十句」——那是十轮，
     * 3 人 × 3 = 9 次/轮 × 10 轮 = 90 次调用，用户毫无察觉。
     * 所以这里额外记一个本群累计值，超限就要求用户确认再继续。
     */
    private val _budget = MutableStateFlow(GroupBudget.Usage())
    val budget: StateFlow<GroupBudget.Usage> = _budget.asStateFlow()

    /**
     * 当前在场成员数（不含人类）。
     *
     * **直接数 group_members 的行数**，不要用「members ∩ allCompanions」——
     * 角色表是另一个异步流，刚进群时可能还没到，交集会算成 0，
     * 弹窗就会显示「1 位成员」这种一眼假的信息（真机踩到过）。
     */
    fun speakerCount(): Int = members.value.size

    private fun memberIds(): Set<Long> = members.value.map { it.companionId }.toSet()

    /** 本群的轮数上限（来自 conversations.maxRounds，默认 12）。 */
    private var maxRounds: Int = 12

    init {
        viewModelScope.launch {
            runCatching {
                db.conversationDao().getById(conversationId)?.maxRounds ?: 12
            }.onSuccess { maxRounds = it.coerceAtLeast(1) }
        }
    }

    /**
     * 这一轮大概会调几次模型、花多少钱（给发送前的提示用）。
     */
    fun estimate(): GroupBudget.CallEstimate {
        val n = speakerCount().coerceAtLeast(1)
        return GroupBudget.estimateCalls(n, maxRounds = maxRounds)
    }

    /**
     * 发送前问一句：这一条会触发多少调用？
     *
     * 用户原话是「群聊的预算，要不然在此之前提示一下」——
     * 群聊一次发言 ≠ 一次调用，实测平均每次请求 5 万 tokens，
     * 一轮 9 次就相当于私聊 9 句话的量。不说清楚很容易把额度跑掉。
     */
    fun needsBudgetNotice(): Boolean = true

    fun resetBudget() {
        _budget.value = _budget.value.reset()
    }

    fun send(
        text: String,
        attachmentIds: List<Long> = emptyList(),
        quote: QuoteSnapshot? = null,
    ) {
        val content = text.trim()
        if (content.isEmpty() && attachmentIds.isEmpty()) return
        if (_state.value.running) {
            // 人类插话：先叫停，再重新开始，回合计数清零
            engine.interrupt(conversationId)
        }
        job?.cancel()
        job = viewModelScope.launch {
            _toolBubbles.value = emptyList()
            _state.value = State(running = true)
            val human = engine.appendHumanMessage(conversationId, content, attachmentIds, quote)
            val mentions = GroupChatEngine.mentions(human.mentions)
            var turns = 0
            engine.startRound(GroupRun(conversationId, initialTurnIndex = 0), mentions).collect { event ->
                reduce(event)
                if (event is GroupEvent.Message && event.message.role == "assistant") turns++
            }
            // 这一轮结束后结算用量：按「开口的条数」记，等于实际调用次数
            _budget.value = _budget.value.spend(turns.coerceAtLeast(1))
            // 群摘要滚动的收尾副作用挂在 GroupOrchestrator.onRoundEnd 上，这里不用再跑
        }
    }

    fun stop() {
        viewModelScope.launch { engine.stop(conversationId) }
        job?.cancel()
        job = null
        _state.value = _state.value.copy(running = false, thinking = emptyMap(), streamingId = 0L, streamingText = "")
    }

    private fun reduce(event: GroupEvent) {
        val s = _state.value
        _state.value = when (event) {
            is GroupEvent.Thinking -> s.copy(
                thinking = s.thinking + (event.companionId to event.senderName),
                running = true,
            )
            is GroupEvent.StreamingStart -> s.copy(
                streamingId = event.companionId,
                streamingName = event.senderName,
                streamingText = "",
                thinking = s.thinking - event.companionId,
            )
            is GroupEvent.Delta -> s.copy(streamingText = event.text)
            is GroupEvent.Message -> s.copy(
                streamingId = 0L,
                streamingText = "",
                thinking = s.thinking - event.message.senderId,
            )
            is GroupEvent.ToolCall -> {
                val current = _toolBubbles.value
                _toolBubbles.value = current + MessageEntity(
                    id = -(current.size + 2).toLong(),
                    conversationId = conversationId,
                    role = "system",
                    content = if (event.ok) {
                        "「${event.senderName}」调用了「${event.label}」插件"
                    } else {
                        "「${event.senderName}」的「${event.label}」插件调用失败"
                    },
                    senderName = "",
                )
                s
            }
            is GroupEvent.DeliveryFailed -> {
                // 发送失败说明：临时居中气泡，不落库、不进 prompt，只跟这一轮一起出现。
                val current = _toolBubbles.value
                _toolBubbles.value = current + MessageEntity(
                    id = -(current.size + 2).toLong(),
                    conversationId = conversationId,
                    role = "system",
                    content = "「${event.senderName}」发送失败：${event.reason}",
                    senderName = "",
                    createdAt = System.currentTimeMillis() + current.size,
                )
                s.copy(thinking = s.thinking - event.companionId)
            }
            is GroupEvent.Silent -> s.copy(thinking = s.thinking - event.companionId)
            is GroupEvent.RoundEnd -> s.copy(
                lastStop = event.reason,
                running = false,
                thinking = emptyMap(),
                streamingId = 0L,
                streamingText = "",
            )
            is GroupEvent.Stopped -> s.copy(running = false)
            is GroupEvent.Failed -> s.copy(error = event.message, running = false, streamingId = 0L)
        }
    }



    suspend fun deleteMessage(id: Long) {
        if (id > 0) db.messageDao().deleteById(id)
    }

    /** 多选批量删除：一次删掉勾选的群消息。 */
    fun deleteMessages(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { db.messageDao().deleteByIds(ids) }
    }

    companion object {
        fun factory(context: Context, conversationId: Long) = DbViewModelFactory(context) {
            GroupChatViewModel(
                db = it,
                conversationId = conversationId,
                pluginManager = (context.applicationContext as? com.rabbitc.aicompanion.CompanionApp)?.pluginManager,
            )
        }

        /** 给 UI 用的 @ 解析（与落库前保持同一套规则）。 */
        fun mentionsIn(text: String, options: List<Pair<Long, String>>): List<Long> =
            MentionParser.parse(text, options.map { (id, name) -> Speaker(id, name, GroupRole.MEMBER, "") })
    }
}
