package com.rabbitc.aicompanion.core.backup

import kotlinx.serialization.Serializable
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.data.db.AppSettingsEntity
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.core.data.db.InsightHistoryEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity

/**
 * `.bak` 信封。API Key 不包含在内。
 *
 * v2 起导出全量（全部角色 + 全部会话/消息），并把好感度历史、心情事件、
 * 收藏、附件、设置、自定义性格标签都纳入备份；AI 服务配置刻意不导出（Key 永不落盘）。
 * 旧字段全部保留默认值，旧备份能读、新备份在旧版本上也只会被忽略未知字段。
 */
@Serializable
data class BackupEnvelope(
    val formatVersion: Int = 2,
    val appVersion: String,
    val exportedAt: Long,
    val companions: List<CompanionEntity> = emptyList(),
    val conversations: List<ConversationEntity> = emptyList(),
    val messages: List<MessageEntity> = emptyList(),
    val memories: List<MemoryEntity> = emptyList(),
    val soulInsights: List<SoulInsightEntity> = emptyList(),
    val insightHistory: List<InsightHistoryEntity> = emptyList(),
    val attachments: List<AttachmentEntity> = emptyList(),
    /** 旧版备份里的 AI 服务配置；新导出恒为空，导入时仍兼容恢复。 */
    val providers: List<BackupProvider> = emptyList(),
    val relationPoints: List<RelationPointEntity> = emptyList(),
    val moodEvents: List<MoodEventEntity> = emptyList(),
    val favorites: List<FavoriteEntity> = emptyList(),
    val appSettings: List<AppSettingsEntity> = emptyList(),
    /** 自定义性格标签目录（原在 SharedPreferences，备份里内联为 JSON）。 */
    val customTraits: CustomTraitCatalog = CustomTraitCatalog(),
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
    val relationPoints: Int = 0,
    val moodEvents: Int = 0,
    val favorites: Int = 0,
    val customTraits: Int = 0,
)

enum class ImportStrategy {
    MERGE, COPY, OVERWRITE;

    companion object {
        /**
         * 是否需要执行前的二次确认：覆盖全部会先清空本机数据再写入，破坏性最大；
         * 合并 / 新建副本都不动现有数据，不必再叠一道弹窗打扰。
         */
        fun requiresConfirm(strategy: ImportStrategy): Boolean = strategy == OVERWRITE
    }
}
