package com.rabbitc.aicompanion.core.forward

import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.relation.RelationDirective
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 从另一段会话提炼「能安全带给别人的背景」。
 *
 * 文档 §3 的核心结论：**做摘要引入，不做原文转发**。风险不是「费 token」，是
 * **人格污染**——LLM 天生模仿输入风格，把 B 的原话塞给 A，A 下一句就开始像 B 说话，
 * 而且会写进历史，不可逆。摘要成第三人称后，模仿冲动大幅下降，token 也省 ~90%。
 *
 * 另一个隐蔽风险是**记忆污染**：A 会把 B 的经历记成自己的。所以下面两处是硬约束：
 * - 摘要的措辞必须明确「你不在场、这不是你的经历」（见 [ForwardDigest.render]）；
 * - 摘要**不落库**，只作为一次性 user 消息拼进当前请求（见 `DshContext.extraContext`），
 *   而且这一轮的回复跳过自动记忆提取（见 `ChatViewModel.sendWithBackground`）。
 */
class ForwardSummarizer(
    private val completer: suspend (AiEndpointConfig, List<ChatMessage>) -> String,
) {

    data class Digest(
        val people: String,
        val relationship: String,
        val events: String,
        /** 群聊来源才有：谁在场、群里什么气氛。 */
        val groupContext: String = "",
    ) {
        /**
         * 注入文本。
         *
         * 头部那句「你不在场」是文档 §3.2 防护第一条，**不能删也不能改成「用户想让你知道」**——
         * 后者会诱导角色把这段经历认领成自己的。
         */
        fun render(sourceLabel: String): String = buildString {
            append("【用户带来的背景｜你不在场，以下是用户和另一个人的对话，只作背景】\n")
            append("来源：$sourceLabel（第三人称转述，不是原话）\n")
            if (people.isNotBlank()) append("- 人物：$people\n")
            if (relationship.isNotBlank()) append("- 关系：$relationship\n")
            if (events.isNotBlank()) append("- 发生了什么：$events\n")
            if (groupContext.isNotBlank()) append("- 群体背景：$groupContext\n")
            append("这些不是你和用户之间发生过的事——这不是你的经历。只作背景：" +
                "不要模仿其中任何人的语气，也不要把它记成你自己的经历。")
        }
    }

    companion object {
        /** 摘要调用要便宜：一次调用、短输出、关思考。 */
        const val MAX_OUTPUT_TOKENS = 400
        private const val TRANSCRIPT_LIMIT = 8000
        private const val PER_MESSAGE_LIMIT = 400
        private const val SOURCE_MESSAGES = 60

        /** 给注入块用的标记，测试与 mock 服务器都靠它识别这条请求。 */
        const val TASK_MARKER = "【转发摘要任务】"

        /**
         * 把消息压成一份紧凑的转写材料。
         *
         * 关系哨兵必须剥掉（那是客户端协议，喂给模型它会学着输出）；
         * 每条消息截到 400 字，总长 8000 字，避免摘要调用本身比聊天还贵。
         */
        fun transcript(messages: List<MessageEntity>, isGroup: Boolean): String {
            val sb = StringBuilder()
            var used = 0
            messages.takeLast(SOURCE_MESSAGES).forEach { m ->
                val raw = if (m.role == "assistant") {
                    RelationDirective.parseAndStrip(m.content).first
                } else {
                    m.content
                }
                val clean = raw.trim().take(PER_MESSAGE_LIMIT)
                if (clean.isEmpty()) return@forEach
                val speaker = if (isGroup && m.role == "user") {
                    m.senderName.ifBlank { "用户" }
                } else if (m.role == "user") {
                    "用户"
                } else {
                    "对方"
                }
                val line = "$speaker：$clean\n"
                if (used + line.length > TRANSCRIPT_LIMIT) return@forEach
                sb.append(line)
                used += line.length
            }
            return sb.toString().trim()
        }

        /** 摘要 prompt。规则写成固定清单，比让模型自己发挥稳定得多。 */
        fun prompt(transcript: String, isGroup: Boolean, focus: String): String = buildString {
            append(TASK_MARKER).append("你是一个中立的信息压缩器，不是任何角色。\n")
            append("把下面这段「用户和另一个人（或群）的对话」压成第三人称要点。\n")
            append("硬性规则：\n")
            append("1. 只输出一个 JSON 对象，不要解释、不要代码块。\n")
            append("2. **全部用第三人称转述**；禁止复述原话，禁止模仿任何人的语气。\n")
            append("3. 不评价、不建议，只写人物、关系、发生了什么。\n")
            if (isGroup) append("4. 这是群聊：额外写清群体背景（谁在场、群里什么气氛）。\n")
            if (focus.isNotBlank()) {
                append("用户特别想了解：").append(focus.take(200)).append("。围绕这一点挑材料。\n")
            }
            append("总字数不超过 200 字。\n")
            append("格式：{\"people\":\"...\",\"relationship\":\"...\",\"events\":\"...\",\"groupContext\":\"...\"}\n\n")
            append("【对话材料】\n").append(transcript)
        }

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * 宽容解析：中转站爱套 ```json 代码块、爱在前后加一句「好的」。
         *
         * **失败时返回空摘要而不是原文**——这是刻意的 fail-closed：宁可让 A 没拿到背景，
         * 也不能把 B 的原话直接喂过去造成人格污染。
         */
        fun parse(raw: String): Digest? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val obj = runCatching {
                json.parseToJsonElement(raw.substring(start, end + 1)) as? JsonObject
            }.getOrNull() ?: return null

            fun field(key: String) = obj[key]?.jsonPrimitive?.content?.trim().orEmpty()
            val digest = Digest(
                people = field("people"),
                relationship = field("relationship"),
                events = field("events"),
                groupContext = field("groupContext"),
            )
            return if (digest.people.isEmpty() && digest.events.isEmpty()) null else digest
        }
    }

    /**
     * 真正跑一次摘要调用。
     *
     * @param endpoint 用**当前角色**的服务配置——摘要是给当前角色看的，用它自己的服务最省事；
     *   同时把它压成非流式 + 小输出 + 关思考，避免为一次后台调用花掉整条流的钱。
     */
    suspend fun summarize(
        endpoint: AiEndpointConfig,
        sourceLabel: String,
        messages: List<MessageEntity>,
        isGroup: Boolean,
        focus: String = "",
    ): Digest {
        val t = transcript(messages, isGroup)
        if (t.isBlank()) return Digest(people = "", relationship = "", events = "（那段会话没有可读内容）")
        val cheap = endpoint.copy(
            streaming = false,
            maxOutputTokens = MAX_OUTPUT_TOKENS,
            thinkingMode = 1, // 关思考：摘要不需要思维链
        )
        val raw = completer(cheap, listOf(ChatMessage("user", prompt(t, isGroup, focus))))
        return parse(raw) ?: Digest(
            people = "",
            relationship = "",
            events = "（背景材料的摘要没能完成，已丢弃，避免原文造成模仿）",
        )
    }
}

/** 默认实现：走后台通道（lane 1），别把聊天主通道的 KV 前缀冲掉。 */
fun forwardSummarizer(): ForwardSummarizer {
    val client = AiClient(AiClient.Lane.AUX)
    return ForwardSummarizer { config, messages -> client.completeChat(config, messages) }
}
