package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 长期记忆提取器。
 *
 * 从最近对话中提取候选记忆，默认进入「待确认」状态，
 * 用户确认后才启用并进入 Prompt 上下文。
 */
object MemoryExtractor {

    /**
     * 进入「待确认」的最低置信度。
     *
     * 低于 0.85 的候选直接丢掉：模型经常给出 0.6～0.8 的模糊猜测，
     * 全塞进待确认会把列表刷满，反而让真正值得记住的事被淹没。
     */
    const val MIN_CONFIDENCE = 0.85

    @Serializable
    data class Candidate(
        val content: String,
        val category: String = "其他",
        val confidence: Double = 0.5,
        val sourceMessageId: Long = 0,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private const val SYSTEM_PROMPT =
        "你是记忆提取助手。从给定的对话中提取值得长期记住的关于用户的信息" +
            "（身份、偏好、重要事件、关系信息、习惯等）。\n" +
            "只输出一个 JSON 数组，不要输出其他内容。每个元素格式：" +
            "{\"content\":\"简短陈述\",\"category\":\"基本信息|偏好|事件|关系|其他\",\"confidence\":0.0到1.0,\"sourceMessageId\":消息id数字}\n" +
            "只提取置信度 ≥0.85 的候选；不确定、只是猜测就不要输出。\n" +
            "没有可提取内容时输出 []。不要提取临时、琐碎或涉及敏感隐私（身份证号、密码等）的内容。"

    /** 组装提取请求消息。消息列表需包含 id 信息。 */
    fun buildPrompt(recentMessages: List<MessageEntity>): List<ChatMessage> {
        val transcript = recentMessages.joinToString("\n") { m ->
            "[消息id=${m.id}][${if (m.role == "user") "用户" else "角色"}] ${m.content.take(500)}"
        }
        return listOf(
            ChatMessage("system", SYSTEM_PROMPT),
            ChatMessage("user", transcript),
        )
    }

    /** 执行提取，返回候选记忆列表（解析失败返回空列表）。 */
    suspend fun extract(endpoint: AiEndpointConfig, recentMessages: List<MessageEntity>): List<Candidate> {
        if (recentMessages.isEmpty()) return emptyList()
        val client = AiClient(AiClient.Lane.AUX)
        val raw = client.completeChat(
            endpoint.copy(maxOutputTokens = endpoint.maxOutputTokens.coerceAtMost(1024)),
            buildPrompt(recentMessages),
        )
        return parse(raw).filter { isReliable(it.confidence) }
    }

    /** 这条候选够不够可信，够才进待确认。 */
    fun isReliable(confidence: Double): Boolean = confidence >= MIN_CONFIDENCE

    /** 解析模型输出（容忍代码块包裹）。 */
    fun parse(raw: String): List<Candidate> {
        val text = raw.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(Candidate.serializer()), text.substring(start, end + 1))
        }.getOrElse { emptyList() }
    }
}
