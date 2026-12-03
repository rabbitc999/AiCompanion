package com.rabbitc.aicompanion.core.data.db

import androidx.room.Entity
import kotlinx.serialization.Serializable
import androidx.room.Index
import androidx.room.PrimaryKey

/** 亲爱的Ta（伴侣角色）。 */
@Serializable
@Entity(tableName = "companions")
data class CompanionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val avatarUri: String? = null,
    /** 人格设定 JSON：互动风格/关系动态/情绪特征/对话表达标签 + 强度滑块。 */
    val personalityJson: String = "{}",
    /** 关系阶段：初识 / 熟悉 / 亲密 / 稳定。 */
    val relationshipStage: String = "初识",
    /** 绑定的 AI 服务配置 id，0 表示使用默认服务。 */
    val boundProviderId: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 会话。 */
@Serializable
@Entity(
    tableName = "conversations",
    indices = [Index("companionId")],
)
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val companionId: Long,
    val title: String = "新会话",
    val summary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 聊天消息。 */
@Serializable
@Entity(
    tableName = "messages",
    indices = [Index("conversationId"), Index("createdAt")],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    /** user / assistant / system */
    val role: String,
    val content: String,
    val attachmentIds: String = "",
    /** 是否已被记忆提取流程分析。 */
    val analyzed: Boolean = false,
    /** 收藏消息。 */
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/** 长期记忆。 */
@Serializable
@Entity(
    tableName = "memories",
    indices = [Index("companionId")],
)
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val companionId: Long,
    val content: String,
    /** 分类：基本信息 / 偏好 / 事件 / 关系 / 其他。 */
    val category: String = "其他",
    val confidence: Double = 0.0,
    val sourceMessageId: Long = 0,
    /** 用户确认后才启用。 */
    val confirmed: Boolean = false,
    val enabled: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/** 灵魂画像洞察。 */
@Serializable
@Entity(
    tableName = "soul_insights",
    indices = [Index("companionId")],
)
data class SoulInsightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val companionId: Long,
    /** 维度：沟通方式 / 情绪表达 / 兴趣主题 / 压力应对 / 关系需求 / 决策倾向 / 近期状态。 */
    val dimension: String,
    val description: String,
    /** 证据消息 id 的 JSON 数组。 */
    val evidenceMessageIds: String = "[]",
    val evidenceCount: Int = 0,
    val confidence: Double = 0.0,
    val version: Int = 1,
    val enabled: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 附件元数据。 */
@Serializable
@Entity(tableName = "attachments")
data class AttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long = 0,
    val localPath: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0,
    /** 加密文件引用（预留）。 */
    val encryptedRef: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** 画像版本历史。 */
@Serializable
@Entity(
    tableName = "insight_history",
    indices = [Index("insightId")],
)
data class InsightHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val insightId: Long,
    val version: Int,
    val description: String,
    val confidence: Double,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 简单键值设置。 */
@Serializable
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/** AI 服务配置。API Key 以加密引用形式保存在 apiKeyRef，不落明文。 */
@Serializable
@Entity(tableName = "ai_providers")
data class AiProviderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** OPENAI_COMPATIBLE / ANTHROPIC / CUSTOM */
    val protocol: String = "OPENAI_COMPATIBLE",
    val baseUrl: String,
    val model: String,
    val temperature: Double = 0.8,
    val maxOutputTokens: Int = 2048,
    val streaming: Boolean = true,
    val supportsVision: Boolean = false,
    /** 思考模式：0=跟随服务商默认，1=关闭，2=开启（DeepSeek V4 等思考模型用）。 */
    val thinkingMode: Int = 0,
    /** 密钥安全存储引用：ks:<alias>:<ivB64>:<ctB64> */
    val apiKeyRef: String = "",
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)
