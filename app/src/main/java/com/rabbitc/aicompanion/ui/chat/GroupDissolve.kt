package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 解散群聊：消息、成员、会话行、拼合头像一起删掉。
 *
 * 四步必须同进同退——只删会话不删成员，`group_members` 会留一堆指向不存在会话的脏行；
 * 只删消息不删头像文件，重开一个同名群还会看到旧头像。
 *
 * 入口只有一个：聊天设置页（群聊 → 危险操作）。群设置页里那一个已经撤掉，
 * 两个入口做同一件事最容易「一处改了另一处忘了」。
 */
object GroupDissolve {

    suspend fun dissolve(context: Context, db: AppDatabase, conversationId: Long) {
        withContext(Dispatchers.IO) {
            db.messageDao().deleteByConversation(conversationId)
            db.groupMemberDao().removeByConversation(conversationId)
            db.conversationDao().delete(conversationId)
            GroupAvatar.file(context.applicationContext, conversationId).delete()
        }
    }
}
