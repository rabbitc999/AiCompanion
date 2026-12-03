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
)

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE companionId = :companionId ORDER BY updatedAt DESC")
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
                ORDER BY m.createdAt DESC LIMIT 1) AS lastMessage
        FROM companions p
        LEFT JOIN conversations c
          ON c.id = (SELECT id FROM conversations WHERE companionId = p.id ORDER BY updatedAt DESC LIMIT 1)
        ORDER BY updatedAt DESC
        """,
    )
    fun observeChatList(): Flow<List<ChatListRow>>

    @Query("SELECT * FROM conversations WHERE companionId = :companionId ORDER BY updatedAt DESC")
    suspend fun getByCompanion(companionId: Long): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getById(id: Long): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE companionId = :companionId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatest(companionId: Long): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity): Long

    @Query("UPDATE conversations SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long = System.currentTimeMillis())

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun getByConversation(conversationId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC LIMIT :limit")
    suspend fun getRecent(conversationId: Long, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getById(id: Long): MessageEntity?

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity): Long

    @Update
    suspend fun update(message: MessageEntity)

    @Query("UPDATE messages SET content = :content, analyzed = :analyzed WHERE id = :id")
    suspend fun updateContent(id: Long, content: String, analyzed: Boolean)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteByConversation(conversationId: Long)

    @Query("UPDATE messages SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId IN (SELECT id FROM conversations WHERE companionId = :companionId)")
    suspend fun countByCompanion(companionId: Long): Int

    @Query("SELECT MAX(createdAt) FROM messages WHERE conversationId IN (SELECT id FROM conversations WHERE companionId = :companionId)")
    suspend fun lastMessageTime(companionId: Long): Long?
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

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories WHERE companionId = :companionId ORDER BY createdAt DESC")
    fun observeByCompanion(companionId: Long): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE companionId = :companionId ORDER BY createdAt DESC")
    suspend fun getByCompanion(companionId: Long): List<MemoryEntity>

    @Query(
        "SELECT * FROM memories WHERE companionId = :companionId AND confirmed = 1 AND enabled = 1 " +
            "ORDER BY confidence DESC, createdAt DESC LIMIT :limit",
    )
    suspend fun getEnabled(companionId: Long, limit: Int = 20): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: MemoryEntity): Long

    @Query("UPDATE memories SET confirmed = :confirmed, enabled = :enabled WHERE id = :id")
    suspend fun setConfirmed(id: Long, confirmed: Boolean, enabled: Boolean)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM memories WHERE companionId = :companionId")
    suspend fun deleteByCompanion(companionId: Long)
}

@Dao
interface SoulInsightDao {
    @Query("SELECT * FROM soul_insights WHERE companionId = :companionId ORDER BY updatedAt DESC")
    fun observeByCompanion(companionId: Long): Flow<List<SoulInsightEntity>>

    @Query("SELECT * FROM soul_insights WHERE companionId = :companionId ORDER BY updatedAt DESC")
    suspend fun getByCompanion(companionId: Long): List<SoulInsightEntity>

    @Query("SELECT * FROM soul_insights WHERE companionId = :companionId AND enabled = 1")
    suspend fun getEnabled(companionId: Long): List<SoulInsightEntity>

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
}
