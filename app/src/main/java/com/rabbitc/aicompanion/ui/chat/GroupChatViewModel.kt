package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import com.rabbitc.aicompanion.core.group.GroupChatEngine
import com.rabbitc.aicompanion.core.group.GroupEvent
import com.rabbitc.aicompanion.core.group.GroupRun
import com.rabbitc.aicompanion.core.group.MentionParser
import com.rabbitc.aicompanion.core.group.Speaker
import com.rabbitc.aicompanion.core.group.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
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
) : ViewModel() {

    private val engine = com.rabbitc.aicompanion.core.group.GroupEngines.create(db)

    private val _conversation = MutableStateFlow<ConversationEntity?>(null)

    /** 会话本身没有 observe 单条：初始化拉一次，群设置/世界观改完在 [updateSetting] 里刷新。 */
    val conversation: StateFlow<ConversationEntity?> = _conversation.asStateFlow()

    init {
        viewModelScope.launch { _conversation.value = db.conversationDao().getById(conversationId) }
    }

    val messages: StateFlow<List<MessageEntity>> =
        db.messageDao().observeByConversation(conversationId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    /** 人类发言：先落库（含 @ 解析），再开一轮。 */
    /** 保存「角色扮演 / 世界观设定」，下一次发言就生效（不用重建群）。 */
    fun updateSetting(setting: String) {
        viewModelScope.launch {
            db.conversationDao().setSetting(conversationId, setting.trim())
            _conversation.value = db.conversationDao().getById(conversationId)
        }
    }

    /** 从系统相册选一张图 → 拷进 filesDir 并登记附件，返回附件 id（失败返回 0）。 */
    suspend fun addImage(context: Context, uri: android.net.Uri): Long = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "attachments").apply { mkdirs() }
            val dest = File(dir, "grp_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            } ?: return@runCatching 0L
            db.attachmentDao().upsert(
                AttachmentEntity(localPath = dest.absolutePath, mimeType = "image/jpeg", sizeBytes = dest.length()),
            )
        }.getOrDefault(0L)
    }

    fun send(text: String, attachmentIds: List<Long> = emptyList()) {
        val content = text.trim()
        if (content.isEmpty() && attachmentIds.isEmpty()) return
        if (_state.value.running) {
            // 人类插话：先叫停，再重新开始，回合计数清零
            engine.interrupt(conversationId)
        }
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = State(running = true)
            val human = engine.appendHumanMessage(conversationId, content, attachmentIds)
            val mentions = GroupChatEngine.mentions(human.mentions)
            var turns = 0
            engine.startRound(GroupRun(conversationId, initialTurnIndex = 0), mentions).collect { event ->
                reduce(event)
                if (event is GroupEvent.Message && event.message.role == "assistant") turns++
            }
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

    suspend fun setFavorite(message: MessageEntity, favorite: Boolean) =
        db.messageDao().setFavorite(message.id, favorite)

    companion object {
        fun factory(context: Context, conversationId: Long) = DbViewModelFactory(context) {
            GroupChatViewModel(it, conversationId)
        }

        /** 给 UI 用的 @ 解析（与落库前保持同一套规则）。 */
        fun mentionsIn(text: String, options: List<Pair<Long, String>>): List<Long> =
            MentionParser.parse(text, options.map { (id, name) -> Speaker(id, name, GroupRole.MEMBER, "") })
    }
}
