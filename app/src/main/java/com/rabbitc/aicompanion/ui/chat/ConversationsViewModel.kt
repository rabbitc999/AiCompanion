package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

/** 消息列表页：每个角色一行 + 最近会话的最后一条消息。 */
class ConversationsViewModel(db: AppDatabase) : ViewModel() {

    val rows = db.conversationDao().observeChatList()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    companion object {
        fun factory(context: Context) = DbViewModelFactory(context) { ConversationsViewModel(it) }
    }
}
