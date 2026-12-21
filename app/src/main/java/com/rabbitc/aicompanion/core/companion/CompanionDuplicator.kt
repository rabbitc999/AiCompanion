package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.relation.Affinity
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.CooldownState
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind

/**
 * 复制角色：产品里「开一段新会话」的唯一方式。
 *
 * 口径（AGENTS.md §5）：一个角色只有一段单聊，不做多会话；想要重开一段，就复制这个角色。
 * 副本的默认档案**继承原角色**（名字带后缀，好感度 / 关系类型原样），用户可在复制页里
 * 改成自己想要的值。人设、性别、扮演资料、AI 服务、头像都照搬；列表状态（置顶 / 未读 /
 * 隐藏）属于上一段关系，一律清零。
 *
 * 记忆是否带走由 [DuplicateOptions.copyMemory] 决定：关掉就是「同一个人、从头认识」；
 * 打开则带走聊天摘要、关系变化历史，并原样搬运旧版长期记忆 / 灵魂画像数据（兼容）——见 [copyMemoryTo]。
 * 聊天消息本身**永远不带**，这是「新会话」和「存档复制」的分界线。
 */
object CompanionDuplicator {

    /** 新角色关系阶段：跟随好感度档位，和关系页的口径一致。 */
    fun stageFor(affinity: Int): String = when (AffinityTier.of(affinity)) {
        AffinityTier.HOSTILE, AffinityTier.COLD, AffinityTier.STRANGER -> "初识"
        AffinityTier.ACQUAINTED, AffinityTier.CLOSE -> "熟悉"
        AffinityTier.INTIMATE -> "亲密"
        AffinityTier.DEVOTED -> "稳定"
    }

    /**
     * 复制页里的全部选择。默认继承原角色，名字由调用方先去重好再传进来。
     *
     * @param copyMemory 是否整包带走记忆（摘要 / 长期记忆 / 画像 / 关系历史）。
     */
    data class DuplicateOptions(
        val name: String,
        val kind: RelationKind,
        val affinity: Int,
        val copyMemory: Boolean,
    )

    /**
     * 生成一个副本实体（id=0，等 Room 分配）。纯函数，不碰数据库。
     *
     * 只改用户明确编辑过的名字 / 关系类型 / 好感度，其余设定（扮演资料、性别、
     * 稳定度、人格标签）原样保留。冷静期是**隐藏的临时状态**，不能带进新关系。
     */
    fun buildCopy(
        existing: CompanionEntity,
        options: DuplicateOptions,
        now: Long = System.currentTimeMillis(),
    ): CompanionEntity {
        val profile = RelationCodec.read(existing.personalityJson).copy(
            kind = options.kind,
            affinity = Affinity.clamp(options.affinity),
            cooldown = CooldownState(),
        )
        return existing.copy(
            id = 0,
            name = options.name,
            personalityJson = RelationCodec.write(existing.personalityJson, profile),
            relationshipStage = stageFor(profile.affinity),
            createdAt = now,
            updatedAt = now,
            pinned = false,
            unreadCount = 0,
            hidden = false,
        )
    }

    /** 记忆副本：新角色一段带摘要的会话 + 三类按角色隔离的表。纯映射，便于单测。 */
    data class MemoryCopy(
        val conversation: ConversationEntity,
        val memories: List<MemoryEntity>,
        val insights: List<SoulInsightEntity>,
        val relationPoints: List<RelationPointEntity>,
    )

    /**
     * 把原角色的记忆映射成新角色的副本数据。
     *
     * 关键两点：
     * - **摘要连游标一起带走**。游标归零会让下一次滚动把窗口外的旧对话重新摘要一遍，
     *   刚复制过来的记忆立刻被盖掉（和用户改写 / 删除摘要同样的坑）。
     * - **取代链做 id 重映射**。memories 里 `supersedesId` / `supersededBy` 指向旧库的行，
     *   直接抄过去会串到别的角色；先插入拿到新 id，再按 old→new 回填。
     */
    fun buildMemoryCopy(
        sourceConversation: ConversationEntity?,
        sourceMemories: List<MemoryEntity>,
        sourceInsights: List<SoulInsightEntity>,
        sourcePoints: List<RelationPointEntity>,
        targetCompanionId: Long,
        targetName: String,
        now: Long = System.currentTimeMillis(),
    ): MemoryCopy {
        // id 先留 0 由 Room 分配；插入后 remapMemories 用 oldId→newId 回填取代链
        val staged = sourceMemories.map { it.copy(id = 0, companionId = targetCompanionId) }
        return MemoryCopy(
            conversation = ConversationEntity(
                companionId = targetCompanionId,
                title = "与${targetName}的对话",
                summary = sourceConversation?.summary.orEmpty(),
                summaryCursor = sourceConversation?.summaryCursor ?: 0,
                createdAt = now,
                updatedAt = now,
            ),
            memories = staged,
            insights = sourceInsights.map {
                it.copy(id = 0, companionId = targetCompanionId, updatedAt = now)
            },
            relationPoints = sourcePoints.map {
                it.copy(id = 0, companionId = targetCompanionId)
            },
        )
    }

    /**
     * 插入后回填取代链：把每行里指向旧 id 的引用换成新 id。
     *
     * @param source 原始记忆（带旧 id），顺序必须与插入时一致。
     * @param insertedIds 每条插入后 Room 分配的新 id，第 i 个对应 source[i]。
     */
    fun remapMemories(
        source: List<MemoryEntity>,
        insertedIds: List<Long>,
        targetCompanionId: Long,
    ): List<MemoryEntity> {
        val idMap = source.map { it.id }.zip(insertedIds).toMap()
        return source.mapIndexed { index, old ->
            old.copy(
                id = insertedIds[index],
                companionId = targetCompanionId,
                supersedesId = replaceId(old.supersedesId, idMap),
                supersededBy = replaceId(old.supersededBy, idMap),
                sourceMessageId = 0, // 消息没复制，旧消息 id 留着只会指向别人的记录
            )
        }
    }

    /**
     * 替换 id。
     * @param value 值
     * @param map 映射表
     * @param Long>) 输入参数 Long>)
     */
    private fun replaceId(value: Long, map: Map<Long, Long>): Long =
        if (value == 0L) 0L else map[value] ?: 0L

    /**
     * 落库：调用方先把副本写进 companions 拿到新 id，再调本方法整包复制记忆。
     * 放在 Dispatchers.IO 里执行。
     */
    suspend fun copyMemoryTo(db: AppDatabase, sourceId: Long, target: CompanionEntity, now: Long = System.currentTimeMillis()) {
        val sourceConv = db.conversationDao().getLatest(sourceId)
        val build = buildMemoryCopy(
            sourceConversation = sourceConv,
            sourceMemories = db.memoryDao().getByCompanion(sourceId),
            sourceInsights = db.soulInsightDao().getByCompanion(sourceId),
            sourcePoints = db.relationPointDao().getByCompanion(sourceId),
            targetCompanionId = target.id,
            targetName = target.name,
            now = now,
        )
        // 先建带摘要的会话：ensureConversation() 按 companionId 取最新一条，会直接复用它
        db.conversationDao().upsert(build.conversation)

        val sourceMemories = db.memoryDao().getByCompanion(sourceId)
        val newIds = build.memories.map { db.memoryDao().upsert(it) }
        remapMemories(sourceMemories, newIds, target.id).forEach { db.memoryDao().upsert(it) }

        build.insights.forEach { db.soulInsightDao().upsert(it) }
        build.relationPoints.forEach { db.relationPointDao().insert(it) }
    }
}
