package com.rabbitc.aicompanion.core.forward

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity

/** 转发目标：按角色认会话（一个角色一段）。 */
data class ForwardTarget(val companionId: Long, val name: String)

/**
 * 把一份转发快照发到若干单聊会话。
 *
 * 转发本身不是提问，落库后不主动触发 AI 回复；是否追问由用户在目标会话里决定。
 */
object ForwardSender {
    /** 发送消息。 */
    suspend fun send(
        db: AppDatabase,
        targets: List<ForwardTarget>,
        snapshot: ForwardSnapshot,
        selfName: String,
    ) {
        val content = ForwardSnapshot.encode(snapshot)
        targets.forEach { target ->
            // 和 ChatViewModel.ensureConversation 同一口径：按角色取最新一段，没有就建一段
            val conversationId =
                db.conversationDao().getByCompanion(target.companionId).firstOrNull()?.id
                    ?: db.conversationDao().upsert(
                        ConversationEntity(
                            companionId = target.companionId,
                            title = target.name,
                        ),
                    )
            db.messageDao().upsert(
                MessageEntity(
                    conversationId = conversationId,
                    role = ForwardSnapshot.ROLE,
                    content = content,
                    senderName = selfName,
                ),
            )
            db.conversationDao().touch(conversationId)
        }
    }
}
