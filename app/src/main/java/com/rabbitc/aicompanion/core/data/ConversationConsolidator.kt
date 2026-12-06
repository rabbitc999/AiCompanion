package com.rabbitc.aicompanion.core.data

import androidx.room.withTransaction
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ConversationEntity

/**
 * 单聊「一个角色一段会话」的收口。
 *
 * 产品口径：角色不做多会话——想开新会话就**复制角色**，副本是一个人、也是一段新关系。
 * 老版本和旧备份里同一个角色可能留下多段单聊，这里把它们并成一段：
 * 消息全部改挂到最新那段，旧会话行的称场（summary）作废重算，其余会话行删掉。
 *
 * 幂等：没有重复时什么都不做，所以可以在每次冷启动后无脑跑一遍。
 */
object ConversationConsolidator {

    /**
     * 从同一角色的多段会话里挑要保留的那段。
     *
     * 更新时间最晚的优先；时间相同再看 id，保证结果稳定（不依赖查询顺序）。
     */
    fun keeperOf(conversations: List<ConversationEntity>): ConversationEntity? =
        conversations.maxWithOrNull(compareBy({ it.updatedAt }, { it.id }))

    /** 把同一角色的多段单聊并成一段；群聊完全不碰。 */
    suspend fun merge(db: AppDatabase) {
        db.withTransaction {
            val singles = db.conversationDao().getByType(ConversationEntity.TYPE_SINGLE)
            singles.groupBy { it.companionId }.forEach { (_, group) ->
                if (group.size <= 1) return@forEach
                val keep = keeperOf(group) ?: return@forEach
                val dropIds = group.map { it.id }.filter { it != keep.id }

                db.messageDao().reassignConversation(dropIds, keep.id)
                db.conversationDao().deleteByIds(dropIds)

                // 合并后这段会话的时间线应以最晚的那段为准，列表排序才不会突然倒退
                val newest = group.maxOf { it.updatedAt }
                if (newest > keep.updatedAt) db.conversationDao().touch(keep.id, newest)

                // 摘要是按旧会话的轮次算的；并进来一批消息后轮次全变了，直接作废等重算
                if (keep.summary.isNotEmpty()) db.conversationDao().setSummary(keep.id, "", 0)
            }
        }
    }
}
