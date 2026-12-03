package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import com.rabbitc.aicompanion.core.data.db.MessageEntity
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

    /** 执行分析。 */
    suspend fun analyze(endpoint: AiEndpointConfig, recentMessages: List<MessageEntity>): List<RawInsight> {
        if (recentMessages.size < 6) return emptyList()
        val client = OpenAiCompatibleClient()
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
