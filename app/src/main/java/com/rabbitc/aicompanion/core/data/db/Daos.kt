package com.rabbitc.aicompanion.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CompanionDao {
    @Query("SELECT * FROM companions ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<CompanionEntity>>

    @Query("SELECT * FROM companions ORDER BY updatedAt DESC")
    suspend fun getAll(): List<CompanionEntity>

    @Query("SELECT * FROM companions WHERE id = :id")
    suspend fun getById(id: Long): CompanionEntity?

    @Query("SELECT * FROM companions WHERE name = :name")
    suspend fun findByName(name: String): List<CompanionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(companion: CompanionEntity): Long

    @Query("DELETE FROM companions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE companions SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long = System.currentTimeMillis())

    /**
     * 删除本机 AI 服务时清掉角色绑定。
     * 不清的话 `AiServiceResolver` 会拿一个不存在的 id 查库，最后报「尚未配置 AI 服务」，
     * 用户根本不知道是刚才删模型留下的脏引用。
     */
    @Query("UPDATE companions SET boundProviderId = 0, updatedAt = :now WHERE boundProviderId IN (:ids)")
    suspend fun clearProviderBinding(ids: List<Long>, now: Long = System.currentTimeMillis())

    @Query("UPDATE companions SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE companions SET unreadCount = unreadCount + :delta WHERE id = :id")
    suspend fun addUnread(id: Long, delta: Int = 1)

    @Query("UPDATE companions SET unreadCount = 0 WHERE id = :id")
    suspend fun clearUnread(id: Long)

    @Query("UPDATE companions SET hidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: Long, hidden: Boolean)
}

/**
 * 消息列表（首页）的一行：一个角色 + 它的最近会话。
 * 没有会话的角色也会出现在列表里，预览显示「打个招呼吧」。
 */
data class ChatListRow(
    val companionId: Long,
    val companionName: String,
    val relationshipStage: String,
    /** 角色自己选的头像预设下标（为空表示按 id 自动分配）。 */
    val avatarRef: String?,
    val conversationId: Long?,
    val updatedAt: Long,
    val lastMessage: String?,
    val pinned: Boolean = false,
    val unreadCount: Int = 0,
    val hidden: Boolean = false,
)

/** 群聊列表的一行（会话列表页里画成一条「群」）。 */
data class GroupListRow(
    val conversationId: Long,
    val title: String,
    /** 拼合头像缓存路径，为空时由群成员现场兜底。 */
    val avatarPath: String,
    val updatedAt: Long,
    val memberCount: Int,
    val lastMessage: String?,
    val lastSenderName: String?,
    val pinned: Boolean = false,
    val unreadCount: Int = 0,
    val hidden: Boolean = false,
)

@Dao
interface GroupMemberDao {
    @Query("SELECT * FROM group_members WHERE conversationId = :conversationId ORDER BY sortOrder ASC, id ASC")
    fun observeByConversation(conversationId: Long): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members WHERE conversationId = :conversationId ORDER BY sortOrder ASC, id ASC")
    suspend fun getByConversation(conversationId: Long): List<GroupMemberEntity>

    @Query("SELECT * FROM group_members WHERE companionId = :companionId")
    suspend fun getByCompanion(companionId: Long): List<GroupMemberEntity>

    @Query("SELECT * FROM group_members WHERE conversationId = :conversationId AND companionId = :companionId LIMIT 1")
    suspend fun find(conversationId: Long, companionId: Long): GroupMemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(member: GroupMemberEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(members: List<GroupMemberEntity>)

    @Query("UPDATE group_members SET role = :role WHERE conversationId = :conversationId AND companionId = :companionId")
    suspend fun updateRole(conversationId: Long, companionId: Long, role: String)

    @Query("UPDATE group_members SET stance = :stance WHERE conversationId = :conversationId AND companionId = :companionId")
    suspend fun updateStance(conversationId: Long, companionId: Long, stance: String)

    @Query("DELETE FROM group_members WHERE conversationId = :conversationId AND companionId = :companionId")
    suspend fun remove(conversationId: Long, companionId: Long)

    @Query("DELETE FROM group_members WHERE conversationId = :conversationId")
    suspend fun removeByConversation(conversationId: Long)

    @Query("DELETE FROM group_members WHERE companionId = :companionId")
    suspend fun removeByCompanion(companionId: Long)
}

@Dao
interface ConversationDao {    @Query("SELECT * FROM conversations WHERE companionId = :companionId ORDER BY updatedAt DESC")
    fun observeByCompanion(companionId: Long): Flow<List<ConversationEntity>>

    /** 对话列表页：每个角色一行，取最近一次会话与最后一条消息。 */
    @Query(
        """
        SELECT p.id AS companionId,
               p.name AS companionName,
               p.relationshipStage AS relationshipStage,
               p.avatarUri AS avatarRef,
               c.id AS conversationId,
               COALESCE(c.updatedAt, p.updatedAt) AS updatedAt,
               (SELECT m.content FROM messages m WHERE m.conversationId = c.id
                ORDER BY m.createdAt DESC LIMIT 1) AS lastMessage,
               p.pinned AS pinned,
               p.unreadCount AS unreadCount,
               p.hidden AS hidden
        FROM companions p
        LEFT JOIN conversations c
          ON c.id = (SELECT id FROM conversations WHERE companionId = p.id ORDER BY updatedAt DESC LIMIT 1)
        ORDER BY p.pinned DESC, updatedAt DESC
        """,
    )
    fun observeChatList(): Flow<List<ChatListRow>>

    /**
     * 群聊列表：一个群一行 + 成员数 + 最后一条消息（[ListItemRow.lastSenderName] 用来画「名字：」）。
     * 消息预览排除 system 提示，免得「已达到本群 12 轮上限」盖住真正的聊天内容。
     */
    @Query(
        """
        SELECT c.id AS conversationId,
               c.title AS title,
               c.avatarPath AS avatarPath,
               c.updatedAt AS updatedAt,
               (SELECT COUNT(*) FROM group_members g WHERE g.conversationId = c.id) AS memberCount,
               (SELECT m.content FROM messages m WHERE m.conversationId = c.id AND m.role != 'system'
                ORDER BY m.createdAt DESC, m.id DESC LIMIT 1) AS lastMessage,
               (SELECT m.senderName FROM messages m WHERE m.conversationId = c.id AND m.role != 'system'
                ORDER BY m.createdAt DESC, m.id DESC LIMIT 1) AS lastSenderName,
               c.pinned AS pinned,
               c.unreadCount AS unreadCount,
               c.hidden AS hidden
        FROM conversations c
        WHERE c.type = 'group'
        ORDER BY c.pinned DESC, c.updatedAt DESC
        """,
    )
    fun observeGroupList(): Flow<List<GroupListRow>>

    /** 全部会话：单聊每角色只有一段，这里主要给「从其他会话引入背景」的来源列表用。 */
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    /** 启动预热用：一次取全部会话（含 id），配合 RecentMessageCache 预载最近消息。 */
    @Query("SELECT * FROM conversations")
    suspend fun getAllForPreload(): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE companionId = :companionId ORDER BY updatedAt DESC")
    suspend fun getByCompanion(companionId: Long): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE type = :type ORDER BY updatedAt DESC")
    suspend fun getByType(type: String): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getById(id: Long): ConversationEntity?

    /** 摘要页用：AI 压缩落库后，页面上的摘要与信息熵要能立刻跟着变。 */
    @Query("SELECT * FROM conversations WHERE id = :id")
    fun observeById(id: Long): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE companionId = :companionId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatest(companionId: Long): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity): Long

    @Query("UPDATE conversations SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long = System.currentTimeMillis())

    @Query("UPDATE conversations SET summary = :summary, summaryCursor = :cursor WHERE id = :id")
    suspend fun setSummary(id: Long, summary: String, cursor: Int)

    @Query("UPDATE conversations SET avatarPath = :path WHERE id = :id")
    suspend fun setAvatarPath(id: Long, path: String)

    @Query("UPDATE conversations SET maxRounds = :maxRounds WHERE id = :id")
    suspend fun setMaxRounds(id: Long, maxRounds: Int)

    @Query("UPDATE conversations SET topic = :topic WHERE id = :id")
    suspend fun setTopic(id: Long, topic: String)

    @Query("UPDATE conversations SET title = :title WHERE id = :id")
    suspend fun setTitle(id: Long, title: String)

    /** 群设定 / 角色扮演提示词（schema 5）。 */
    @Query("UPDATE conversations SET setting = :setting WHERE id = :id")
    suspend fun setSetting(id: Long, setting: String)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun delete(id: Long)

    /** 合并会话用：一次删掉被并入的旧会话行。 */
    @Query("DELETE FROM conversations WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE conversations SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE conversations SET unreadCount = unreadCount + :delta WHERE id = :id")
    suspend fun addUnread(id: Long, delta: Int = 1)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :id")
    suspend fun clearUnread(id: Long)

    @Query("UPDATE conversations SET hidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: Long, hidden: Boolean)
}

@Dao
interface MessageDao {
    /**
     * 懒加载窗口：先倒序取最近 [limit] 条，再按时间正序返回给列表。
     *
     * 用子查询而不是 `ORDER BY ... ASC LIMIT`——后者拿到的是最早 N 条，方向正好相反。
     * 两层都带 id 做二级排序，和 [getLatest] 的口径保持一致，避免同一秒内多条消息顺序抖动。
     */
    @Query(
        "SELECT * FROM (" +
            "SELECT * FROM messages WHERE conversationId = :conversationId " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit" +
            ") ORDER BY createdAt ASC, id ASC",
    )
    fun observeWindow(conversationId: Long, limit: Int): Flow<List<MessageEntity>>

    /** 会话总条数：界面用它判断「上面还有没有更早消息」，到头就不再触发加载。 */
    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :conversationId")
    fun observeCount(conversationId: Long): Flow<Int>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun getByConversation(conversationId: Long): List<MessageEntity>

    /** 最近 N 条（倒序取，调用方需要正序时 `.asReversed()`）；上下文/重试必须用它。 */
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun getLatest(conversationId: Long, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getById(id: Long): MessageEntity?

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 多选批量删除：一次删掉勾选的消息，避免逐条回调把列表刷花。 */
    @Query("DELETE FROM messages WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity): Long

    @Update
    suspend fun update(message: MessageEntity)

    @Query("UPDATE messages SET content = :content, analyzed = :analyzed WHERE id = :id")
    suspend fun updateContent(id: Long, content: String, analyzed: Boolean)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteByConversation(conversationId: Long)

    /** 合并会话用：把旧会话的消息一次性改挂到保留的会话上。 */
    @Query("UPDATE messages SET conversationId = :to WHERE conversationId IN (:from)")
    suspend fun reassignConversation(from: List<Long>, to: Long)

    /** 群聊群摘要增量更新用：数一下这个会话里人类发言过几轮。 */
    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :conversationId AND role = 'user'")
    suspend fun countUserMessages(conversationId: Long): Int

    /** 群摘要取「最近 N 条非 system 消息的原文」（倒序取再反转由调用方做）。 */
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND role != 'system' ORDER BY id DESC LIMIT :limit")
    suspend fun getRecentChatter(conversationId: Long, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND role = 'user' ORDER BY id ASC")
    suspend fun getUserMessages(conversationId: Long): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId IN (SELECT id FROM conversations WHERE companionId = :companionId)")
    suspend fun countByCompanion(companionId: Long): Int

    @Query("SELECT MAX(createdAt) FROM messages WHERE conversationId = :conversationId")
    suspend fun lastMessageTimeForConversation(conversationId: Long): Long?

    @Query("SELECT MAX(createdAt) FROM messages WHERE conversationId IN (SELECT id FROM conversations WHERE companionId = :companionId)")
    suspend fun lastMessageTime(companionId: Long): Long?
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    suspend fun getAll(): List<FavoriteEntity>

    /** 按 id 取一条收藏：发送收藏时用（选择页只回传 id，正文现查现取）。 */
    @Query("SELECT * FROM favorites WHERE id = :id")
    suspend fun getById(id: Long): FavoriteEntity?

    /** 收藏时的去重依据：同一条消息只收一次。 */
    @Query("SELECT COUNT(*) FROM favorites WHERE messageId = :messageId AND messageId > 0")
    suspend fun countByMessage(messageId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity): Long

    @Query("DELETE FROM favorites WHERE id = :id")
    suspend fun delete(id: Long)

    /** 收藏夹「管理」模式的批量删除。 */
    @Query("DELETE FROM favorites WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM favorites")
    suspend fun deleteAll()
}

@Dao
interface InsightHistoryDao {
    @Query("SELECT * FROM insight_history WHERE insightId = :insightId ORDER BY version DESC")
    fun observeByInsight(insightId: Long): Flow<List<InsightHistoryEntity>>

    @Query("SELECT * FROM insight_history WHERE insightId = :insightId ORDER BY version DESC")
    suspend fun getByInsight(insightId: Long): List<InsightHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(history: InsightHistoryEntity): Long

    @Query("DELETE FROM insight_history WHERE insightId = :insightId")
    suspend fun deleteByInsight(insightId: Long)
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE `key` = :key")
    suspend fun get(key: String): AppSettingsEntity?

    @Query("SELECT * FROM app_settings")
    fun observeAll(): Flow<List<AppSettingsEntity>>

    /** 全量导出备份用。 */
    @Query("SELECT * FROM app_settings")
    suspend fun getAll(): List<AppSettingsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: AppSettingsEntity)
}

/** 便捷读写扩展（Room 不支持 DAO 接口默认实现）。 */
suspend fun AppSettingsDao.getBool(key: String, default: Boolean): Boolean =
    get(key)?.value?.toBooleanStrictOrNull() ?: default

suspend fun AppSettingsDao.setBool(key: String, value: Boolean) =
    put(AppSettingsEntity(key, value.toString()))

suspend fun AppSettingsDao.getInt(key: String, default: Int): Int =
    get(key)?.value?.toIntOrNull() ?: default

suspend fun AppSettingsDao.setInt(key: String, value: Int) =
    put(AppSettingsEntity(key, value.toString()))

suspend fun AppSettingsDao.getLong(key: String, default: Long): Long =
    get(key)?.value?.toLongOrNull() ?: default

suspend fun AppSettingsDao.setLong(key: String, value: Long) =
    put(AppSettingsEntity(key, value.toString()))

suspend fun AppSettingsDao.getString(key: String, default: String = ""): String =
    get(key)?.value ?: default

suspend fun AppSettingsDao.setString(key: String, value: String) =
    put(AppSettingsEntity(key, value))

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories WHERE companionId = :companionId ORDER BY createdAt DESC")
    fun observeByCompanion(companionId: Long): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE id = :id")
    suspend fun getById(id: Long): MemoryEntity?

    @Query("SELECT * FROM memories WHERE companionId = :companionId ORDER BY createdAt DESC")
    suspend fun getByCompanion(companionId: Long): List<MemoryEntity>

    /**
     * 当前仍成立的事实：已确认 + 已启用 + 没被新记忆取代。
     *
     * supersededBy != 0 的旧条目仍在库里供追溯和 UI 展示，但绝不再注入 prompt——
     * 否则「叫妹妹」被「叫糖果」覆盖后，两个相反的说法会同时进上下文。
     */
    @Query(
        "SELECT * FROM memories WHERE companionId = :companionId AND confirmed = 1 AND enabled = 1 " +
            "AND supersededBy = 0 AND confidence >= :minConfidence " +
            "ORDER BY confidence DESC, createdAt DESC LIMIT :limit",
    )
    suspend fun getEnabled(
        companionId: Long,
        minConfidence: Double,
        limit: Int = 50,
    ): List<MemoryEntity>

    /** 把某条记忆标记为被 newerId 取代（供语义冲突时调用）。 */
    @Query("UPDATE memories SET supersededBy = :newerId, enabled = 0 WHERE id = :oldId")
    suspend fun markSuperseded(oldId: Long, newerId: Long)

    /** 取同角色下尚未被取代的条目，用于抽取去重 / 冲突判定。 */
    @Query("SELECT * FROM memories WHERE companionId = :companionId AND supersededBy = 0 ORDER BY createdAt DESC")
    suspend fun getActive(companionId: Long): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: MemoryEntity): Long

    @Query("UPDATE memories SET confirmed = :confirmed, enabled = :enabled WHERE id = :id")
    suspend fun setConfirmed(id: Long, confirmed: Boolean, enabled: Boolean)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun delete(id: Long)

    /** 批量删除：一次删掉勾选的记忆。 */
    @Query("DELETE FROM memories WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    /** 批量启用 / 停用：用户点过就算确认过，和单条操作口径一致。 */
    @Query("UPDATE memories SET confirmed = 1, enabled = :enabled WHERE id IN (:ids)")
    suspend fun setEnabledByIds(ids: List<Long>, enabled: Boolean)

    @Query("DELETE FROM memories WHERE companionId = :companionId")
    suspend fun deleteByCompanion(companionId: Long)

    /** 清掉某个角色下低于阈值的待确认记忆（不动用户确认过的）。 */
    @Query("DELETE FROM memories WHERE companionId = :companionId AND confirmed = 0 AND confidence < :threshold")
    suspend fun deleteLowConfidencePending(companionId: Long, threshold: Double): Int

    /** 冷启动全局清理历史遗留的低可信度待确认记忆。 */
    @Query("DELETE FROM memories WHERE confirmed = 0 AND confidence < :threshold")
    suspend fun deleteAllLowConfidencePending(threshold: Double): Int
}

@Dao
interface SoulInsightDao {
    @Query("SELECT * FROM soul_insights WHERE companionId = :companionId ORDER BY updatedAt DESC")
    fun observeByCompanion(companionId: Long): Flow<List<SoulInsightEntity>>

    @Query("SELECT * FROM soul_insights WHERE id = :id")
    suspend fun getById(id: Long): SoulInsightEntity?

    @Query("SELECT * FROM soul_insights WHERE companionId = :companionId ORDER BY updatedAt DESC")
    suspend fun getByCompanion(companionId: Long): List<SoulInsightEntity>

    @Query("SELECT * FROM soul_insights WHERE companionId = :companionId AND enabled = 1")
    suspend fun getEnabled(companionId: Long): List<SoulInsightEntity>

    /**
     * 进 prompt 的画像：高置信 + 未过期的「近期状态」。
     * 列表页仍用 [getEnabled] 展示全量，别把用户看到的内容和模型看到的内容混为一谈。
     */
    @Query(
        "SELECT * FROM soul_insights WHERE companionId = :companionId AND enabled = 1 " +
            "AND confidence >= :minConfidence " +
            "AND (dimension != '近期状态' OR updatedAt >= :recentCutoff)",
    )
    suspend fun getEnabledForPrompt(
        companionId: Long,
        minConfidence: Double,
        recentCutoff: Long,
    ): List<SoulInsightEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(insight: SoulInsightEntity): Long

    @Query("DELETE FROM soul_insights WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AttachmentDao {
    /** 聊天页要用它把消息里的 attachmentIds 还原成本地文件路径。 */
    @Query("SELECT * FROM attachments")
    fun observeAll(): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun getById(id: Long): AttachmentEntity?

    /** 批量取，给「历史里这些附件该显示 [图片] 还是 [文件]」用。 */
    @Query("SELECT * FROM attachments WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<AttachmentEntity>

    /** 查找聊天记录：一次取全，按消息里的附件 id 还原图片 / 文件分类。 */
    @Query("SELECT * FROM attachments")
    suspend fun getAll(): List<AttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(attachment: AttachmentEntity): Long

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AiProviderDao {
    @Query("SELECT * FROM ai_providers ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<AiProviderEntity>>

    @Query("SELECT * FROM ai_providers ORDER BY createdAt ASC")
    suspend fun getAll(): List<AiProviderEntity>

    @Query("SELECT * FROM ai_providers WHERE id = :id")
    suspend fun getById(id: Long): AiProviderEntity?

    @Query("SELECT * FROM ai_providers WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefault(): AiProviderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(provider: AiProviderEntity): Long

    @Query("UPDATE ai_providers SET isDefault = (id = :id)")
    suspend fun setDefault(id: Long)

    @Query("DELETE FROM ai_providers WHERE id = :id")
    suspend fun delete(id: Long)

    /** 一次删掉多条服务；老版本遗留的本机服务在冷启动时用它清掉。 */
    @Query("DELETE FROM ai_providers WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}

/** 好感度变化记录：只存变化，不存每轮快照。 */
@Dao
interface RelationPointDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: RelationPointEntity): Long

    /** 某角色的完整历史，按时间正序（画曲线直接能用）。 */
    @Query("SELECT * FROM relation_history WHERE companionId = :companionId ORDER BY at ASC")
    suspend fun getByCompanion(companionId: Long): List<RelationPointEntity>

    @Query("SELECT * FROM relation_history WHERE companionId = :companionId ORDER BY at DESC LIMIT :limit")
    suspend fun getRecent(companionId: Long, limit: Int): List<RelationPointEntity>

    @Query("DELETE FROM relation_history WHERE companionId = :companionId")
    suspend fun clearFor(companionId: Long)
}

/** 情绪事件：追加写、按时间读；衰减不是数据库的事。 */
@Dao
interface MoodEventDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: MoodEventEntity): Long

    /** 某角色的完整历史，正序（画 24 小时曲线直接能用）。 */
    @Query("SELECT * FROM mood_events WHERE companionId = :companionId ORDER BY at ASC")
    suspend fun getByCompanion(companionId: Long): List<MoodEventEntity>

    /** 最近 24 小时，UI 只展示这个窗口。 */
    @Query("SELECT * FROM mood_events WHERE companionId = :companionId AND at >= :from ORDER BY at ASC")
    suspend fun since(companionId: Long, from: Long): List<MoodEventEntity>

    /** 最近一类事件，用于判断沉默是否还在冷却期。 */
    @Query(
        "SELECT * FROM mood_events WHERE companionId = :companionId AND kind = :kind " +
            "ORDER BY at DESC LIMIT :limit",
    )
    suspend fun byKind(companionId: Long, kind: String, limit: Int = 10): List<MoodEventEntity>

    @Query("DELETE FROM mood_events WHERE companionId = :companionId")
    suspend fun clearFor(companionId: Long)
}
