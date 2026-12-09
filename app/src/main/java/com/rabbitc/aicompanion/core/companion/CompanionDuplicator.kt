package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.Affinity
import com.rabbitc.aicompanion.core.relation.RelationCodec

/**
 * 复制角色：产品里「开一段新会话」的唯一方式。
 *
 * 口径（AGENTS.md §5）：一个角色只有一段单聊，不做多会话；想要重开一段，就复制这个角色。
 * 副本是**同一个人、从头认识**：
 * - 人设立场、扮演资料、性别、绑定的 AI 服务、头像照搬；
 * - 好感度回到新建角色的初始值，关系阶段回到「初识」；
 * - 聊天记录、长期记忆、灵魂画像、情绪事件、好感度曲线一条都不带（它们按新 id 自然为空）。
 *
 * 关系**类型**（情侣 / 闺蜜 / 死党……）属于设定而不是进度，保留不动。
 */
object CompanionDuplicator {

    /** 副本的关系阶段：和新建角色一致。 */
    const val FRESH_STAGE = "初识"

    /**
     * 生成一个「从零开始」的副本实体（id=0，等 Room 分配）。
     *
     * @param copyName 已经去重过的副本名字，命名规则由调用方决定。
     */
    fun freshCopy(
        existing: CompanionEntity,
        copyName: String,
        now: Long = System.currentTimeMillis(),
    ): CompanionEntity {
        val relation = RelationCodec.read(existing.personalityJson)
        // 只把好感度拉回默认；关系类型 / 扮演资料 / 性别都是设定，原样保留
        val freshRelation = relation.copy(affinity = Affinity.DEFAULT)
        return existing.copy(
            id = 0,
            name = copyName,
            personalityJson = RelationCodec.write(existing.personalityJson, freshRelation),
            relationshipStage = FRESH_STAGE,
            createdAt = now,
            updatedAt = now,
            // 列表状态是「那一段关系」的，不该带到副本上
            pinned = false,
            unreadCount = 0,
            hidden = false,
        )
    }
}
