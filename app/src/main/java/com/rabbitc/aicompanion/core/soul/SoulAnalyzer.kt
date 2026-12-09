package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 灵魂画像分析器。
 *
 * 基于聊天内容的概率性洞察，不是心理诊断，不输出确定性人格结论。
 */
object SoulAnalyzer {

    val DIMENSIONS = listOf(
        "沟通方式", "情绪表达", "兴趣主题", "压力应对", "关系需求", "决策倾向", "近期状态",
    )

    @Serializable
    data class RawInsight(
        val dimension: String,
        val description: String,
        /** 证据消息 id 列表。 */
        val evidence: List<Long> = emptyList(),
        val confidence: Double = 0.5,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private const val SYSTEM_PROMPT =
        "你是画像分析助手。基于对话内容，对用户生成概率性洞察。这是概率性观察而非心理诊断，" +
            "描述必须使用\"倾向于 / 可能 / 常表现出\"等概率性措辞，禁止确定性人格结论。\n" +
            "维度限定为：沟通方式、情绪表达、兴趣主题、压力应对、关系需求、决策倾向、近期状态。\n" +
            "只输出一个 JSON 数组，不要输出其他内容。每个元素格式：" +
            "{\"dimension\":\"维度\",\"description\":\"基于证据的描述\",\"evidence\":[消息id数字列表],\"confidence\":0.0到1.0}\n" +
            "对话不足时输出 []。"

    fun buildPrompt(recentMessages: List<MessageEntity>): List<ChatMessage> {
        val transcript = recentMessages.takeLast(80).joinToString("\n") { m ->
            "[消息id=${m.id}][${if (m.role == "user") "用户" else "角色"}] ${m.content.take(300)}"
        }
        return listOf(
            ChatMessage("system", SYSTEM_PROMPT),
            ChatMessage("user", transcript),
        )
    }

    // ==================== 增量更新（重要轮次自动跑） ====================

    /** 自动更新只看最近 12 条，输入小、单价低。 */
    const val INCREMENTAL_MESSAGE_LIMIT = 12

    /** 正常输出 300～500 tokens，留一点余量。 */
    const val INCREMENTAL_OUTPUT_TOKENS = 600

    /**
     * 增量画像的 system prompt。
     *
     * 和整量分析的关键差别：**只要求输出变化的维度**。每次都重写 7 个维度既贵，
     * 也会让描述在措辞之间来回漂移；没有新证据时返回 `[]`，等于这次不改。
     */
    private const val INCREMENTAL_PROMPT =
        "你是画像更新助手。基于这一小段新对话，维护对用户的概率性画像。\n" +
            "这是概率性观察而非心理诊断；描述用「倾向于 / 可能 / 常表现出」，禁止确定性人格结论。\n" +
            "只输出这轮对话带来变化的维度；没有变化就输出 []。\n" +
            "规则：\n" +
            "- 每个描述不超过 60 字，要补充新信息或更准确，不能只是换一种说法；\n" +
            "- 稳定维度（沟通方式 / 情绪表达 / 兴趣主题 / 压力应对 / 关系需求 / 决策倾向）" +
            "需要至少两条消息或一条明确自述支持；\n" +
            "- 「近期状态」可以更灵敏，但也要有依据；\n" +
            "- 不要因为一句情绪化的话改写人格，不要把临时事件写成长期特征；\n" +
            "- 同一件事只放进一个最贴切的维度，不同维度不要写同一句事实；\n" +
            "- 只输出一个 JSON 数组，不要输出其他内容。每个元素格式：" +
            "{\"dimension\":\"维度\",\"description\":\"基于证据的描述\",\"evidence\":[消息id数字列表],\"confidence\":0.0到1.0}\n" +
            "维度限定为：沟通方式、情绪表达、兴趣主题、压力应对、关系需求、决策倾向、近期状态。"

    /**
     * 增量请求：已有画像 + 本轮新记忆 + 最近对话。
     *
     * 已有画像只带描述、不带置信度和证据，省 token；置信度由模型重新给。
     */
    fun buildIncrementalPrompt(
        existing: List<SoulInsightEntity>,
        recentMessages: List<MessageEntity>,
        newMemories: List<String> = emptyList(),
    ): List<ChatMessage> {
        val portrait = if (existing.isEmpty()) {
            "（还没有画像）"
        } else {
            existing.joinToString("\n") { "- ${it.dimension}：${it.description.take(80)}" }
        }
        val memories = if (newMemories.isEmpty()) {
            "（本轮没有新增长期记忆）"
        } else {
            newMemories.take(6).joinToString("\n") { "- ${it.take(80)}" }
        }
        val transcript = recentMessages.takeLast(INCREMENTAL_MESSAGE_LIMIT).joinToString("\n") { m ->
            "[消息id=${m.id}][${if (m.role == "user") "用户" else "角色"}] ${m.content.take(300)}"
        }
        return listOf(
            ChatMessage("system", INCREMENTAL_PROMPT),
            ChatMessage(
                "user",
                "已有画像：\n$portrait\n\n本轮新增记忆：\n$memories\n\n最近对话：\n$transcript",
            ),
        )
    }

    /** 自动更新入口：失败或内容不足返回空列表，不抛给聊天流程。 */
    suspend fun analyzeIncremental(
        endpoint: AiEndpointConfig,
        existing: List<SoulInsightEntity>,
        recentMessages: List<MessageEntity>,
        newMemories: List<String> = emptyList(),
    ): List<RawInsight> {
        if (recentMessages.size < 2) return emptyList()
        val client = AiClient()
        val raw = client.completeChat(
            endpoint.copy(maxOutputTokens = endpoint.maxOutputTokens.coerceAtMost(INCREMENTAL_OUTPUT_TOKENS)),
            buildIncrementalPrompt(existing, recentMessages, newMemories),
        )
        return parse(raw)
    }

    /** 执行分析。 */
    suspend fun analyze(endpoint: AiEndpointConfig, recentMessages: List<MessageEntity>): List<RawInsight> {
        if (recentMessages.size < 6) return emptyList()
        val client = AiClient()
        val raw = client.completeChat(
            endpoint.copy(maxOutputTokens = endpoint.maxOutputTokens.coerceAtMost(1500)),
            buildPrompt(recentMessages),
        )
        return parse(raw)
    }

    fun parse(raw: String): List<RawInsight> {
        val text = raw.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(RawInsight.serializer()), text.substring(start, end + 1))
        }.getOrElse { emptyList() }.filter { it.dimension in DIMENSIONS }
    }
}
