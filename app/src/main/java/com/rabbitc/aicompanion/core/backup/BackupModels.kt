package com.rabbitc.aicompanion.core.backup

import kotlinx.serialization.Serializable
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.InsightHistoryEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity

/** `.aibackup` 信封。API Key 不包含在内。 */
@Serializable
data class BackupEnvelope(
    val formatVersion: Int = 1,
    val appVersion: String,
    val exportedAt: Long,
    val companions: List<CompanionEntity> = emptyList(),
    val conversations: List<ConversationEntity> = emptyList(),
    val messages: List<MessageEntity> = emptyList(),
    val memories: List<MemoryEntity> = emptyList(),
    val soulInsights: List<SoulInsightEntity> = emptyList(),
    val insightHistory: List<InsightHistoryEntity> = emptyList(),
    val attachments: List<AttachmentEntity> = emptyList(),
    val providers: List<BackupProvider> = emptyList(),
)

/** 服务商配置（不含 API Key，导入后需重新配置）。 */
@Serializable
data class BackupProvider(
    val name: String,
    val protocol: String,
    val baseUrl: String,
    val model: String,
    val temperature: Double,
    val maxOutputTokens: Int,
    val streaming: Boolean,
    val supportsVision: Boolean,
    val supportsWebSearch: Boolean = false,
    val supportsFileParsing: Boolean = false,
    val thinkingMode: Int = 0,
    val isDefault: Boolean,
)

/** 导入冲突预览。 */
@Serializable
data class ImportPreview(
    val companions: Int,
    val conversations: Int,
    val messages: Int,
    val memories: Int,
    val insights: Int,
    val attachmentsSizeBytes: Long,
    /** 本地存在同名角色的数量。 */
    val conflicts: Int,
    val formatVersion: Int,
    val appVersion: String,
    val exportedAt: Long,
)

enum class ImportStrategy { MERGE, COPY, OVERWRITE }
