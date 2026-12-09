package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ChatListRow
import com.rabbitc.aicompanion.core.data.db.GroupListRow
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 消息列表页的一行：单聊、群聊，或「隐藏会话」聚合入口。 */
sealed class ConversationRow {
    abstract val sortTime: Long
    abstract val pinned: Boolean
    abstract val unreadCount: Int

    data class Single(val row: ChatListRow) : ConversationRow() {
        override val sortTime: Long get() = row.updatedAt
        override val pinned: Boolean get() = row.pinned
        override val unreadCount: Int get() = row.unreadCount
    }

    data class Group(val row: GroupListRow) : ConversationRow() {
        override val sortTime: Long get() = row.updatedAt
        override val pinned: Boolean get() = row.pinned
        override val unreadCount: Int get() = row.unreadCount
    }

    /** 收进来的会话统一从这里恢复；未读数是所有隐藏会话之和。 */
    data class Hidden(val sessions: List<ConversationRow>) : ConversationRow() {
        override val sortTime: Long get() = Long.MIN_VALUE
        override val pinned: Boolean get() = false
        override val unreadCount: Int get() = sessions.sumOf { it.unreadCount }
    }
}

/**
 * 消息列表页：单聊 + 群聊混排，按置顶 / 最近更新时间排；隐藏会话收进底部聚合入口。
 */
class ConversationsViewModel(private val db: AppDatabase) : ViewModel() {

    /**
     * 会话行。初始值 null = 数据库还没查出第一帧，**不是「没有会话」**——
     * 界面据此先不画空态，避免冷启动闪一下「还没有角色」。
     *
     * 用 [SharingStarted.Eagerly] 而不是 WhileSubscribed：列表数据要在 ViewModel 建好
     * 就开始查（和 Activity 初始化并行），且离开首页后仍保持最新；WhileSubscribed
     * 会先给一个空初值、等订阅后才查，回到首页容易看到旧数据或空列表。
     */
    val rows: kotlinx.coroutines.flow.StateFlow<List<ConversationRow>?> = combine(
        db.conversationDao().observeChatList(),
        db.conversationDao().observeGroupList(),
    ) { singles, groups ->
        val all = singles.map { ConversationRow.Single(it) } + groups.map { ConversationRow.Group(it) }
        val visible = all.filterNot { it.isHidden() }
        val hidden = all.filter { it.isHidden() }
        val sorted = visible.sortedWith(
            compareByDescending<ConversationRow> { it.pinned }.thenByDescending { it.sortTime },
        )
        if (hidden.isEmpty()) sorted else sorted + ConversationRow.Hidden(
            hidden.sortedByDescending { it.sortTime },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun togglePin(row: ConversationRow) = viewModelScope.launch {
        when (row) {
            is ConversationRow.Single -> db.companionDao().setPinned(row.row.companionId, !row.pinned)
            is ConversationRow.Group -> db.conversationDao().setPinned(row.row.conversationId, !row.pinned)
            is ConversationRow.Hidden -> Unit
        }
    }

    /**
     * 空态里「添加示例角色」：一次铺好自带人设，加完立刻能聊。
     *
     * 逻辑从原来的角色页搬过来（那里已删除），示例角色的定义仍在
     * [com.rabbitc.aicompanion.core.companion.SampleCompanions]。
     */
    fun addSamples(onDone: (List<String>) -> Unit = {}) {
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                com.rabbitc.aicompanion.core.companion.SampleCompanions.addAll(db.companionDao())
            }
            onDone(created)
        }
    }

    /** 隐藏不是删除：角色/群和聊天记录都保留，只是从主列表收起来。 */
    fun setHidden(row: ConversationRow, hidden: Boolean) = viewModelScope.launch {
        setHiddenNow(row, hidden)
    }

    private suspend fun setHiddenNow(row: ConversationRow, hidden: Boolean) {
        when (row) {
            is ConversationRow.Single -> db.companionDao().setHidden(row.row.companionId, hidden)
            is ConversationRow.Group -> db.conversationDao().setHidden(row.row.conversationId, hidden)
            is ConversationRow.Hidden -> row.sessions.forEach { setHiddenNow(it, hidden) }
        }
    }

    private fun ConversationRow.isHidden(): Boolean = when (this) {
        is ConversationRow.Single -> row.hidden
        is ConversationRow.Group -> row.hidden
        is ConversationRow.Hidden -> true
    }

    companion object {
        fun factory(context: Context) = DbViewModelFactory(context) { ConversationsViewModel(it) }
    }
}
