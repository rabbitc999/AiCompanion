package com.rabbitc.aicompanion.core.forward

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity

/** 转发目标：单聊按角色认会话（一个角色一段），群聊按会话 id。 */
sealed class ForwardTarget {
    data class Single(val companionId: Long, val name: String) : ForwardTarget()
    data class Group(val conversationId: Long, val title: String) : ForwardTarget()
}

/**
 * 把一份转发快照发到若干目标会话。
 *
 * 转发本身不是提问，落库后由调用方决定是否触发 AI 回复（单聊静默，群聊可选触发一轮，
 * 因为用户明确要求「转到群里后其他人会立即回应」）。
 *
 * @return 真正落库的群聊会话 id，供调用方触发群聊回合。
 */
object ForwardSender {
    suspend fun send(
        db: AppDatabase,
        targets: List<ForwardTarget>,
        snapshot: ForwardSnapshot,
        selfName: String,
    ): List<Long> {
        val content = ForwardSnapshot.encode(snapshot)
        val groupIds = ArrayList<Long>()
        targets.forEach { target ->
            val conversationId = when (target) {
                is ForwardTarget.Single -> {
                    // 和 ChatViewModel.ensureConversation 同一口径：按角色取最新一段，没有就建一段
                    db.conversationDao().getByCompanion(target.companionId).firstOrNull()?.id
                        ?: db.conversationDao().upsert(
                            ConversationEntity(
                                companionId = target.companionId,
                                title = target.name,
                            ),
                        )
                }
                is ForwardTarget.Group -> target.conversationId.also { groupIds += it }
            }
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
        return groupIds
    }
}
