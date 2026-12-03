package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ChatListRow
import com.rabbitc.aicompanion.core.data.db.GroupListRow
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** 消息列表页的一行：单聊（一个角色）或群聊。 */
sealed class ConversationRow {
    abstract val sortTime: Long

    data class Single(val row: ChatListRow) : ConversationRow() {
        override val sortTime: Long get() = row.updatedAt
    }

    data class Group(val row: GroupListRow) : ConversationRow() {
        override val sortTime: Long get() = row.updatedAt
    }
}

/**
 * 消息列表页：单聊（每个角色一行 + 最近消息）+ 群聊（每个群一行 + 人数 + 最后一条）。
 *
 * 群聊与单聊在同一张列表里混排，按最近更新时间排序——群聊是「客厅」，不该藏在二级页里。
 */
class ConversationsViewModel(db: AppDatabase) : ViewModel() {

    val rows = combine(
        db.conversationDao().observeChatList(),
        db.conversationDao().observeGroupList(),
    ) { singles, groups ->
        val list = singles.map { ConversationRow.Single(it) } + groups.map { ConversationRow.Group(it) }
        list.sortedByDescending { it.sortTime }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    companion object {
        fun factory(context: Context) = DbViewModelFactory(context) { ConversationsViewModel(it) }
    }
}
