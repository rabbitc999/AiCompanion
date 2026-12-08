package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity

/**
 * 编排循环要用到的外部能力。全部抽象成接口，[GroupOrchestrator] 才能是纯 Kotlin、
 * 在 JVM 单测里跑（假 Provider / 假 Store 即可）。
 */
interface GroupProvider {
    /** 某个成员此刻该用哪个服务端点（角色绑定优先，其次默认服务）。 */
    suspend fun resolveEndpoint(companionId: Long): AiEndpointConfig
}

/** 编排过程里需要的一次请求。 */
data class GroupTurn(
    val speaker: CompanionEntity,
    val endpoint: AiEndpointConfig,
    val messages: List<ChatMessage>,
    val maxOutputTokens: Int,
)

/** 一次流式生成：边吐增量边给出最终全文。 */
interface GroupGenerator {
    /**
     * 流式生成；调用方取消协程即取消请求。
     * [onDelta] 在生成过程中逐段回调，[onReasoning] 表示模型在「思考」（仅用于「正在输入…」）。
     */
    suspend fun generate(turn: GroupTurn, onDelta: (String) -> Unit, onReasoning: () -> Unit = {}): String
}

/** 落库与读取（真实实现直接打 Room；单测用内存实现）。 */
interface GroupStore {
    suspend fun conversation(conversationId: Long): ConversationEntity?

    suspend fun members(conversationId: Long): List<GroupMemberEntity>

    suspend fun companions(ids: Collection<Long>): Map<Long, CompanionEntity>

    /** 群聊历史（按时间正序，可含 system 提示）。 */
    suspend fun history(conversationId: Long, limit: Int): List<MessageEntity>

    suspend fun append(message: MessageEntity): MessageEntity

    suspend fun touch(conversationId: Long)
}

/**
 * 群聊事件：UI 只消费这些，不关心编排细节。
 */
sealed class GroupEvent {
    /** 某人开始「正在输入…」（并行预取时可能同时出现多条）。 */
    data class Thinking(val companionId: Long, val senderName: String) : GroupEvent()

    /** 说的这句正在流式刷新。同一时刻最多一个——见 [GroupOrchestrator.activeStreaming]。 */
    data class StreamingStart(val companionId: Long, val senderName: String) : GroupEvent()

    data class Delta(val companionId: Long, val text: String) : GroupEvent()

    /** 说完了、已落库。 */
    data class Message(val message: MessageEntity) : GroupEvent()

    /** 这位成员调用了插件工具；UI 显示临时气泡，不落库。 */
    data class ToolCall(
        val companionId: Long,
        val senderName: String,
        val label: String,
        val ok: Boolean = true,
    ) : GroupEvent()

    /** 这一轮潜水（speak=false、复读、超时），不落库。 */
    data class Silent(val companionId: Long, val reason: String) : GroupEvent()

    /** 一整个回合结束（原因见 [StopReason]）。 */
    data class RoundEnd(val reason: StopReason) : GroupEvent()

    /** 人类中途插话：循环立刻收线（下一次 [GroupOrchestrator.start] 就是新的 COLLECTING）。 */
    data class Stopped(val reason: StopReason) : GroupEvent()

    data class Failed(val message: String) : GroupEvent()
}

enum class StopReason(val label: String, val notice: String) {
    IDLE("空闲", "本轮结束。"),
    USER_INTERRUPT("有人插话", ""),
    MAX_ROUNDS("轮数用尽", "轮数到了，先聊到这。"),
    BUDGET("调用次数用尽", "这一轮大家说得够多了，先停一下。"),
    WALL_CLOCK("时间到", "聊了好一会儿了，先歇一会。"),
    ALL_SILENT("全员沉默", "大家都不太想说话，先歇一会。"),
    LOOPING("在复读", "有人开始在复读了，先停一下。"),
    STOPPED_BY_USER("已暂停", "群聊已暂停。"),
    ERROR("出错", "群聊出错了，先停一下。"),
}

/** 可调参数：单测把超时调小。 */
data class GroupLimits(
    /** 单次请求硬超时：超时视作沉默，不重试整轮。 */
    val requestTimeoutMs: Long = 25_000,
    /** 整轮（人类发一句之后）的墙钟上限。 */
    val wallClockMs: Long = 90_000,
    /**
     * 预算闸：本回合调用次数 ≤ 成员数 × 这个倍数。
     * **现在一次发言只花一次调用**（不再「预取 + 开播」两次），所以 3 人 × 3 次 = 最多 9 条发言，
     * 够跑满 12 轮默认上限的大半；以前同一份预算只够说 3 条（实测一轮 3 句就停了）。
     */
    val callsPerMember: Int = 3,
    /** 防互刷闸：相邻两条回复字符二元组 Jaccard ≥ 这个值就算复读，换人说。 */
    val jaccardLimit: Double = 0.9,
    /**
     * 同一个人最多连说几句（轮流发言）。
     * 实测模型很容易顺着自己上一句继续讲，主持人会一个人把整轮说完——这是内容问题，不是排版问题。
     */
    val maxConsecutivePerPerson: Int = 2,

    /** 同一个人这一刻抛 429 / 网络错误，多久内不再请他。 */
    val memberCooldownMs: Long = 20_000,
)

/** 一个成员的运行时状态。 */
data class Speaker(
    val companionId: Long,
    val name: String,
    val role: String,
    val stance: String,
) {
    val canSpeakSpontaneously: Boolean get() = GroupRole.canSpeakSpontaneously(role)
    val respondsToMention: Boolean get() = GroupRole.respondsToMention(role)
}

/** 一次编排的输入。 */
data class GroupRun(
    val conversationId: Long,
    val startedAt: Long = System.currentTimeMillis(),
    /** 这一轮从第几条机器人发言开始数（人类说话后清零，自动接话时接着上一个回合）。 */
    val initialTurnIndex: Int = 0,
)

/** 从正文里抽 `@名字`，按名字找成员（存 id 不存名字：名字会改）。 */
object MentionParser {
    /**
     * 从纯文本里找被 @ 的成员（支持 `@名字` 与 `＠名字`），按出现顺序返回 id，去重。
     * 长名字优先匹配（`@小兔糖糖` 不会先命中 `@小兔`）。
     */
    fun parse(text: String, members: List<Speaker>): List<Long> {
        if (text.isBlank()) return emptyList()
        val sorted = members.sortedByDescending { it.name.length }
        val found = mutableListOf<Long>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '@' || c == '＠') {
                val rest = text.substring(i + 1)
                val hit = sorted.firstOrNull { it.name.isNotBlank() && rest.startsWith(it.name) }
                if (hit != null) {
                    if (hit.companionId !in found) found += hit.companionId
                    i += 1 + hit.name.length
                    continue
                }
            }
            i++
        }
        return found
    }
}

/** 字符二元组 Jaccard 相似度（标点不算「说了什么」）。 */
fun jaccardSimilarity(a: String, b: String): Double {
    fun normalize(s: String): String = s.filterNot { it.isWhitespace() || it in PUNCTUATION }

    fun grams(s: String): Set<String> {
        val t = normalize(s)
        if (t.length < 2) return if (t.isEmpty()) emptySet() else setOf(t)
        return t.windowed(2).toSet()
    }
    val ga = grams(a)
    val gb = grams(b)
    if (ga.isEmpty() || gb.isEmpty()) return 0.0
    val inter = ga.count { it in gb }
    val union = ga.size + gb.size - inter
    return if (union == 0) 0.0 else inter.toDouble() / union
}

internal const val PUNCTUATION = "，。！？、；：,.!?;:\"'“”‘’…~～-—()（）"

/** 默认的生成器：复用同一个流式入口（远端还是本机，由端点协议决定）。 */
class GroupReplyGenerator(
    private val client: AiClient = AiClient(),
) : GroupGenerator {

    override suspend fun generate(turn: GroupTurn, onDelta: (String) -> Unit, onReasoning: () -> Unit): String {
        val config = turn.endpoint
            .copy(streaming = true, maxOutputTokens = turn.maxOutputTokens.coerceAtLeast(128))
        // 流式重试不能拼接（AGENTS.md §4.3）：客户端已经保证重试时清空 sb，
        // 这里只取 Completed 里的全文，不自己拿增量拼。
        var full = ""
        client.streamChat(config, turn.messages).collect { event ->
            when (event) {
                is OpenAiCompatibleClient.StreamEvent.Delta -> onDelta(event.text)
                is OpenAiCompatibleClient.StreamEvent.ReasoningDelta -> onReasoning()
                is OpenAiCompatibleClient.StreamEvent.Completed -> full = event.fullText
            }
        }
        return full
    }
}
