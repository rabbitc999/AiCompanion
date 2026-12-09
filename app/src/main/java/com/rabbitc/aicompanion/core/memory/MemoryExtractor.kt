package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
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

    /**
     * 低于这个把握的候选连库都不进：模型随口一猜不该刷屏。
     * 0.60～0.85 之间的候选会在重复出现时累计 confidence，达到 [MIN_CONFIDENCE] 才进待确认列表。
     */
    const val MIN_CAPTURE_CONFIDENCE = 0.60

    /** 同一件事再次被抽到时给已有条目加的可信度。 */
    const val REPEAT_BOOST = 0.05

    @Serializable
    data class Candidate(
        val content: String,
        val category: String = "其他",
        val confidence: Double = 0.5,
        val sourceMessageId: Long = 0,
        /**
         * 这条新记忆取代了哪条旧记忆的 id；0 = 不取代。
         *
         * 仅在对话里出现明确改口（如「别叫妹妹了，改叫糖果」）时填旧记忆 id，
         * 客户端据此把旧条目标记为失效，避免新旧两个相反说法同时进 prompt。
         */
        val supersedesId: Long = 0,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private const val SYSTEM_PROMPT =
        "你是记忆提取助手。从给定的对话中提取值得长期记住的关于用户的信息" +
            "（身份、偏好、重要事件、关系信息、习惯等）。\n" +
            "只输出一个 JSON 数组，不要输出其他内容。每个元素格式：" +
            "{\"content\":\"简短陈述\",\"category\":\"基本信息|偏好|事件|关系|其他\",\"confidence\":0.0到1.0,\"sourceMessageId\":消息id数字,\"supersedesId\":0}\n" +
            "supersedesId：只有当对话明确表示改口或更正（如「别叫妹妹了，改叫糖果」「之前说错，是6号线」），" +
            "才填被推翻的那条已有记忆的 id；没有就填 0。输入里会列出已有记忆及其 id。\n" +
            "只提取置信度 ≥0.6 的候选；不确定、只是猜测就不要输出。" +
            "0.6～0.85 的候选会在重复出现后累计，达到 0.85 才提示用户确认。\n" +
            "没有可提取内容时输出 []。不要提取临时、琐碎或涉及敏感隐私（身份证号、密码等）的内容。"

    /** 组装提取请求消息。消息列表需包含 id 信息；已有记忆用于判断改口取代。 */
    fun buildPrompt(
        recentMessages: List<MessageEntity>,
        existingMemories: List<MemoryEntity> = emptyList(),
    ): List<ChatMessage> {
        val transcript = recentMessages.joinToString("\n") { m ->
            "[消息id=${m.id}][${if (m.role == "user") "用户" else "角色"}] ${m.content.take(500)}"
        }
        val existing = if (existingMemories.isEmpty()) "" else {
            "\n\n已有记忆（id | 内容）：\n" + existingMemories.joinToString("\n") { m ->
                "[记忆id=${m.id}] ${m.content.take(120)}"
            }
        }
        return listOf(
            ChatMessage("system", SYSTEM_PROMPT),
            ChatMessage("user", transcript + existing),
        )
    }

    /**
     * 执行提取，返回候选记忆列表（解析失败返回空列表）。
     *
     * 这里不再丢弃低置信候选：调用方会拿它们和已有条目做近似匹配，重复出现才累计。
     * 直接丢掉会让「同一件事换个说法提三次」永远到不了 0.85。
     */
    suspend fun extract(
        endpoint: AiEndpointConfig,
        recentMessages: List<MessageEntity>,
        existingMemories: List<MemoryEntity> = emptyList(),
    ): List<Candidate> {
        if (recentMessages.isEmpty()) return emptyList()
        val client = AiClient()
        val raw = client.completeChat(
            endpoint.copy(maxOutputTokens = endpoint.maxOutputTokens.coerceAtMost(1024)),
            buildPrompt(recentMessages, existingMemories),
        )
        return parse(raw).filter { it.content.isNotBlank() }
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
