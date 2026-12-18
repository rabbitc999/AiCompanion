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
    /** 消息页置顶：只影响列表排序，不改角色本身。 */
    val pinned: Boolean = false,
    /** 未读 AI 消息数；打开会话后清零。 */
    val unreadCount: Int = 0,
    /** 隐藏会话：角色保留，只是从消息主列表收进「隐藏会话」。 */
    val hidden: Boolean = false,
    /**
     * 角色级 AI 属性覆盖总开关。打开后，这个角色用自己的 [aiTemperature] / [aiThinkingMode] /
     * [aiFileParsingOverride] 覆盖所绑定 AI 服务的对应设置。
     * 默认关：老角色行为完全不变。
     */
    val aiOverrideEnabled: Boolean = false,
    /** 覆盖温度；-1 = 跟随服务。有效区间 0.0..1.2。 */
    val aiTemperature: Double = -1.0,
    /** 覆盖思考模式；-1 = 跟随服务，0 = 关，2 = 开。 */
    val aiThinkingMode: Int = -1,
    /** 覆盖文件解析；-1 = 跟随服务，0 = 关，1 = 开。 */
    val aiFileParsingOverride: Int = -1,
)

/**
 * 好感度变化记录（画「从认识到现在」的曲线用）。
 *
 * 只记**变化**，不记每轮快照——一天聊 200 句只有几次数值变动，存快照纯浪费。
 * 曲线起点由 [value] - [delta] 反推（见 `AffinityCurve.from`）。
 */
@Serializable
@Entity(
    tableName = "relation_history",
    indices = [Index("companionId"), Index("at")],
)
data class RelationPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val companionId: Long,
    /** 变化发生的时间。 */
    val at: Long = System.currentTimeMillis(),
    /** 变化后的值。 */
    val value: Int,
    /** 变化量（正=涨，负=跌）。 */
    val delta: Int,
    /** 为什么变：AI 的理由，或「手动调整」。 */
    val note: String = "",
)

/** 情绪事件类型：评价、沉默开始、被哄。表是纯 append，状态变化也靠新事件表达。 */
object MoodEventKind {
    const val APPRAISAL = "appraisal"
    const val SILENCE = "silence"
    const val SOOTHE = "soothe"
}

/**
 * 情绪事件（schema 7）。
 *
 * 只存**变化**，不存每轮快照；衰减在读取时惰性算，不写回。二维坐标是 v / a，
 * [tension] 是「井间跃迁」用的隐变量，平时只增不减，只有真正被安抚才清零。
 * [why] 存的是评价而不是事件原文（「我觉得她根本不在乎我」而不是「她没回消息」），
 * 这也是隐式第三维——掌控感从文字里补算，不加列。
 */
@Serializable
@Entity(
    tableName = "mood_events",
    indices = [Index("companionId"), Index("at")],
)
data class MoodEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val companionId: Long,
    val at: Long = System.currentTimeMillis(),
    /** 愉悦度 −1..1。 */
    val v: Double,
    /** 唤醒度 0..1。 */
    val a: Double,
    /** 张力 0..1。 */
    val tension: Double,
    /** 评价理由，不写事件原文。 */
    val why: String = "",
    /** 责任归属：对方 / 自己 / 无主体。 */
    val cause: String = "",
    val kind: String = MoodEventKind.APPRAISAL,
    /** 仅 [kind] = SILENCE 时有效：这次沉默持续几分钟。 */
    val durationMin: Int = 0,
    /** 仅 [kind] = SILENCE 时有效：已经哄过几次。 */
    val sootheCount: Int = 0,
)

/**
 * 会话。一个角色只有一段会话，[companionId] 指向角色。
 *
 * [summaryCursor] 记的是滚动摘要已经消化到第几条用户发言，复制角色时必须连它一起带走，
 * 否则清零会把旧对话的摘要重新捞回来盖掉新记忆。
 */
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
    val summaryCursor: Int = 0,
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
    /** 历史列：收藏功能已移除，仅保留兼容旧库 / 旧备份；不要再写入或展示。 */
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** 发送者名字快照：转发 / 导出 / 查找时显示当时的叫法，改名不回填历史。 */
    val senderName: String = "",
    /** 本轮 relation.delta；JSON Output 后不再把哨兵写进正文，好感度提示靠这个字段。 */
    val relationDelta: Int = 0,
    /** 本轮情绪变化提示；空 = 没有明显变化。 */
    val moodHint: String = "",
    /** 引用消息 id；0 = 没有引用。原消息删了也不影响气泡里的引用块。 */
    val quoteId: Long = 0,
    /** 引用快照：发送时原消息的发送者名字。 */
    val quoteSender: String = "",
    /** 引用快照：原消息时间。 */
    val quoteTime: Long = 0,
    /** 引用快照：原消息正文（已剥掉关系 / 情绪哨兵）。 */
    val quoteContent: String = "",
)

/**
 * 发送引用时带上的快照。
 *
 * 只用于「气泡里画引用块 + 落库」，不参与 prompt：被引用的消息本来就还在历史里，
 * 没必要再把同一段文字塞给模型一遍。
 */
data class QuoteSnapshot(
    val messageId: Long,
    val sender: String,
    val time: Long,
    val content: String,
)

/**
 * 收藏消息（schema 13）。
 *
 * 存的是**快照**而不是消息 id 的引用：消息被删、聊天记录被清、甚至角色被删之后，
 * 收藏夹里的内容仍然在。这也是「爱心文件夹」能当独立目录用的前提。
 */
@Serializable
@Entity(
    tableName = "favorites",
    indices = [Index("savedAt"), Index("messageId")],
)
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 来源消息 id；仅用于去重，消息删了也不影响这一条。 */
    val messageId: Long = 0,
    val conversationId: Long = 0,
    /** user / assistant（system 收藏不了）。 */
    val role: String = "user",
    /** 发送者名字快照。 */
    val senderName: String = "",
    /** 正文快照（已剥掉关系 / 情绪哨兵）。 */
    val content: String = "",
    /** 原消息时间。 */
    val createdAt: Long = 0,
    /** 收藏时间：收藏夹按它倒序。 */
    val savedAt: Long = System.currentTimeMillis(),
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
    /**
     * 取代意图：>0 表示这条新记忆会取代 id 等于该值的旧记忆（抽取时由模型判断）。
     *
     * 落库时先存着，等用户确认/启用这条新记忆时才真正执行取代，避免待确认阶段就
     * 让旧事实提前失效。0 = 不取代任何条目。
     */
    val supersedesId: Long = 0,
    /**
     * 被取代标记：>0 表示这条记忆已被 id 等于该值的新记忆取代，不再是当前事实。
     *
     * 查询当前事实时按它过滤，但仍保留记录供追溯。0 = 未被取代。
     */
    val supersededBy: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

/** 旧版灵魂画像洞察：功能已删除，仅留数据兼容（备份 / 复制搬运）。 */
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
    /** 服务商 Files API 返回的 file_id；空 = 走本地解析或纯图片。 */
    val remoteFileId: String = "",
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
    /** 是否声明服务端联网搜索工具（DeepSeek 的 deepseek_web_search / read_url）。 */
    val supportsWebSearch: Boolean = false,
    /** 是否把文件交给服务商解析。关闭 = 走本地抽取（默认，行为不变）。 */
    val supportsFileParsing: Boolean = false,
    /** 思考模式：0=跟随服务商默认，1=关闭，2=开启（DeepSeek V4 等思考模型用）。 */
    val thinkingMode: Int = 0,
    /** 密钥安全存储引用：ks:<alias>:<ivB64>:<ctB64> */
    val apiKeyRef: String = "",
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)
