package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * 编排循环的阀门测试。这里钉死的是「群里能不能真的聊起来」的几条硬口径：
 * 严格轮流、沉默不判整轮结束、一条发言只花一次调用、连说上限、全员沉默兜底。
 *
 * 改 [GroupOrchestrator] 之前先读这组断言——它们对应的是真实模型下暴露过的三个问题：
 * ①主持人一个人把整轮说完；②一个沉默就整轮结束（一轮只剩 1～3 句）；③预取+开播让预算翻倍。
 */
class GroupOrchestratorTest {

    private val endpoint = AiEndpointConfig(
        baseUrl = "https://example.com",
        model = "test",
        temperature = 0.8,
        maxOutputTokens = 200,
        streaming = true,
        apiKey = "sk-test",
    )

    private val topics = listOf("周末出门太挤", "宅家更省钱", "路线得先定", "预算要先谈", "多花钱换省心", "先看天气再说")

    /** 内存版存储。 */
    private class FakeStore(
        private val conversation: ConversationEntity,
        members: List<GroupMemberEntity>,
        companions: List<CompanionEntity>,
        history: List<MessageEntity> = emptyList(),
    ) : GroupStore {
        val messages = history.toMutableList()
        private val memberList = members
        private val companionMap = companions.associateBy { it.id }
        private var nextId = 1000L

        override suspend fun conversation(conversationId: Long) = conversation
        override suspend fun members(conversationId: Long) = memberList
        override suspend fun companions(ids: Collection<Long>) = companionMap.filterKeys { it in ids }
        override suspend fun history(conversationId: Long, limit: Int) = synchronized(messages) { messages.takeLast(limit) }
        override suspend fun append(message: MessageEntity): MessageEntity {
            val saved = message.copy(id = nextId++)
            synchronized(messages) { messages += saved }
            return saved
        }
        override suspend fun touch(conversationId: Long) = Unit
    }

    private class FakeProvider(private val endpoint: AiEndpointConfig) : GroupProvider {
        override suspend fun resolveEndpoint(companionId: Long) = endpoint
    }

    /**
     * 按 [answer] 给回答；带流式回调（只回正文的一半，模拟边流边播）。
     */
    private class FakeGenerator(
        private val answer: suspend (turn: GroupTurn, callIndex: Int) -> String,
    ) : GroupGenerator {
        val calls = AtomicInteger(0)
        val speakers = mutableListOf<String>()
        override suspend fun generate(turn: GroupTurn, onDelta: (String) -> Unit, onReasoning: () -> Unit): String {
            speakers += turn.speaker.name
            val text = answer(turn, calls.getAndIncrement())
            val body = GroupReply.parse(text).text
            if (body.isNotEmpty()) onDelta(text.substring(0, text.indexOf(body) + body.length / 2))
            return text
        }
    }

    private fun companions(vararg names: String) = names.mapIndexed { i, n ->
        CompanionEntity(id = i + 1L, name = n)
    }

    private fun members(vararg roles: String) = roles.mapIndexed { i, r ->
        GroupMemberEntity(id = i + 1L, conversationId = 1, companionId = i + 1L, role = r, sortOrder = i)
    }

    private fun conversation(maxRounds: Int) = ConversationEntity(
        id = 1,
        companionId = 0,
        title = "测试群",
        type = ConversationEntity.TYPE_GROUP,
        maxRounds = maxRounds,
    )

    private fun reply(text: String, next: String = "") =
        """{"speak": true, "text": "$text", "next": "$next"}"""

    private fun line(name: String, k: Int) = reply("$name 的第${k}句：${topics[k % topics.size]}")

    /** 「必须说」的强制提示：同时兼容 hint 与「大家都沉默了」两种写法。 */
    private fun isForced(turn: GroupTurn): Boolean =
        turn.messages.any { it.role == "system" && (it.content.contains("必须") || it.content.contains("沉默")) }

    private fun orchestrator(
        store: GroupStore,
        generator: GroupGenerator,
        limits: GroupLimits = GroupLimits(),
    ) = GroupOrchestrator(store, FakeProvider(endpoint), generator, limits)

    // ------------------------------------------------------------------ 轮数 / 预算 / 墙钟

    @Test
    fun `stops at max rounds with turn indexes advancing`() = runTest {
        val store = FakeStore(
            conversation(3),
            members(GroupRole.HOST, GroupRole.MEMBER, GroupRole.LURKER),
            companions("A", "B", "C"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        val events = withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }

        assertEquals(StopReason.MAX_ROUNDS, events.filterIsInstance<GroupEvent.RoundEnd>().first().reason)
        val spoken = store.messages.filter { it.role == "assistant" }
        assertEquals(3, spoken.size)
        assertEquals(listOf(1, 2, 3), spoken.map { it.turnIndex })
    }

    @Test
    fun `one spoken line costs exactly one model call`() = runTest {
        val store = FakeStore(
            conversation(3),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("A", "B"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        // 以前「预取 + 开播」一条要花两次，2 人 × 3 = 6 的预算只够说 3 条；现在 3 条 = 3 次调用
        assertEquals(3, store.messages.count { it.role == "assistant" })
        assertEquals(3, gen.calls.get())
    }

    @Test
    fun `budget gate stops right after the last affordable line`() = runTest {
        val store = FakeStore(
            conversation(50),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("A", "B"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        val limits = GroupLimits(callsPerMember = 1, wallClockMs = 60_000)
        val events = withTimeout(20_000) { orchestrator(store, gen, limits).start(GroupRun(1), emptyList()).toList() }

        assertEquals(2, gen.calls.get())
        assertEquals(2, store.messages.count { it.role == "assistant" })
        assertEquals(StopReason.BUDGET, events.filterIsInstance<GroupEvent.RoundEnd>().first().reason)
    }

    @Test
    fun `wall clock gate stops`() = runTest {
        val store = FakeStore(
            conversation(50),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("A", "B"),
        )
        val gen = FakeGenerator { turn, k ->
            delay(30)
            line(turn.speaker.name, k)
        }
        val limits = GroupLimits(wallClockMs = 40)
        val events = withTimeout(20_000) {
            orchestrator(store, gen, limits).start(GroupRun(1, startedAt = System.currentTimeMillis() - 1000), emptyList()).toList()
        }
        assertTrue(events.filterIsInstance<GroupEvent.RoundEnd>().first().reason == StopReason.WALL_CLOCK)
        assertTrue(gen.calls.get() < 50)
    }

    // ------------------------------------------------------------------ 轮流 / 沉默

    @Test
    fun `speakers take strict turns and nobody repeats twice in a row`() = runTest {
        val store = FakeStore(
            conversation(6),
            members(GroupRole.HOST, GroupRole.MEMBER, GroupRole.MEMBER),
            companions("A", "B", "C"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        val order = store.messages.filter { it.role == "assistant" }.map { it.senderName }
        assertEquals(6, order.size)
        assertEquals("三个人都要轮到：$order", 3, order.toSet().size)
        for (i in 1 until order.size) assertTrue("第 $i 位和上一位重复：$order", order[i] != order[i - 1])
    }

    @Test
    fun `a silent member is skipped and the round carries on`() = runTest {
        val store = FakeStore(
            conversation(2),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("话多的", "沉默的"),
        )
        val gen = FakeGenerator { turn, k ->
            if (turn.speaker.name == "沉默的") """{"speak": false, "text": "", "next": ""}"""
            else line(turn.speaker.name, k)
        }
        val events = withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        // 沉默的人不阻塞：另一个照样把 2 轮走完（以前这里会直接判整轮结束）
        assertEquals(2, store.messages.count { it.role == "assistant" })
        assertTrue(store.messages.filter { it.role == "assistant" }.all { it.senderName == "话多的" })
        assertEquals(StopReason.MAX_ROUNDS, events.filterIsInstance<GroupEvent.RoundEnd>().first().reason)
    }

    @Test
    fun `rate limited member is skipped and the others carry on`() = runTest {
        val store = FakeStore(
            conversation(2),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("被限流的", "正常的"),
        )
        val gen = FakeGenerator { turn, k ->
            if (turn.speaker.name == "被限流的") throw AiException.RateLimit("429")
            line(turn.speaker.name, k)
        }
        val events = withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        assertFalse(events.filterIsInstance<GroupEvent.Message>().any { it.message.senderName == "被限流的" })
        assertEquals(2, store.messages.count { it.role == "assistant" })
    }

    @Test
    fun `same person cannot speak more than maxConsecutivePerPerson in a row`() = runTest {
        val store = FakeStore(
            conversation(6),
            members(GroupRole.HOST, GroupRole.MEMBER, GroupRole.MEMBER),
            companions("A", "B", "C"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        val limits = GroupLimits(maxConsecutivePerPerson = 2)
        withTimeout(20_000) { orchestrator(store, gen, limits).start(GroupRun(1), emptyList()).toList() }
        val spoken = store.messages.filter { it.role == "assistant" }.map { it.senderName }
        var run = 1
        for (i in 1 until spoken.size) {
            run = if (spoken[i] == spoken[i - 1]) run + 1 else 1
            assertTrue("连续了 $run 次：$spoken", run <= 2)
        }
        assertTrue(spoken.size >= 2)
    }

    @Test
    fun `all silent forces exactly one person and then ends`() = runTest {
        val store = FakeStore(
            conversation(12),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("A", "B"),
        )
        val gen = FakeGenerator { turn, _ ->
            // 只在「强制」那次才开口；其余一律沉默
            if (isForced(turn)) reply("那我就说了，我觉得可以") else """{"speak": false, "text": "", "next": ""}"""
        }
        val events = withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        val spoken = events.filterIsInstance<GroupEvent.Message>()
        val names = spoken.map { it.message.senderName }
        // 「强制」只发一次（给主持人），之后整轮收线：总量不该超过在场人数
        assertTrue("实际 $names", names.size in 1..2)
        // 不会无限兜底：同一个人的兜底最多一次
        assertTrue("主持人兜底了多次：$names", names.count { it == "A" } <= 1)
        assertEquals(StopReason.ALL_SILENT, events.filterIsInstance<GroupEvent.RoundEnd>().first().reason)
    }

    @Test
    fun `all silent forever still ends with the fallback line`() = runTest {
        val store = FakeStore(
            conversation(12),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("A", "B"),
        )
        val gen = FakeGenerator { _, _ -> """{"speak": false, "text": "", "next": ""}""" }
        val events = withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        assertEquals(StopReason.ALL_SILENT, events.filterIsInstance<GroupEvent.RoundEnd>().first().reason)
        // 只强制一次：给了兜底文案，不会无限兜底
        assertEquals(1, store.messages.count { it.role == "assistant" })
        assertEquals(1, events.filterIsInstance<GroupEvent.Message>().size)
    }

    // ------------------------------------------------------------------ 群友互相点名

    @Test
    fun `a member named by a teammate gets to speak even if it is a lurker`() = runTest {
        val store = FakeStore(
            conversation(4),
            members(GroupRole.HOST, GroupRole.LURKER),
            companions("阿砚", "老周"),
        )
        val gen = FakeGenerator { turn, k ->
            // 主持人喊老周说话；老周是潜水，但被群友点名了，也必须能接上
            if (turn.speaker.name == "阿砚") reply("老周，你说两句，${topics[k % topics.size]}") else line(turn.speaker.name, k)
        }
        withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        val names = store.messages.filter { it.role == "assistant" }.map { it.senderName }
        assertTrue("被点名的潜水成员没说话：$names", "老周" in names)
    }

    @Test
    fun `mention of a lurker by the user still works`() = runTest {
        val store = FakeStore(
            conversation(2),
            members(GroupRole.HOST, GroupRole.LURKER),
            companions("阿砚", "老周"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        val events = withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), listOf(2L)).toList() }
        assertEquals("老周", events.filterIsInstance<GroupEvent.Message>().first().message.senderName)
    }

    // ------------------------------------------------------------------ @ / next / 流式

    @Test
    fun `mentioned member speaks first`() = runTest {
        val store = FakeStore(
            conversation(2),
            members(GroupRole.HOST, GroupRole.MEMBER, GroupRole.LURKER),
            companions("A", "B", "C"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        val events = withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), listOf(3L)).toList() }
        assertEquals("C", events.filterIsInstance<GroupEvent.Message>().first().message.senderName)
    }

    @Test
    fun `next field hands the turn to the named member`() = runTest {
        val store = FakeStore(
            conversation(3),
            members(GroupRole.HOST, GroupRole.MEMBER, GroupRole.MEMBER),
            companions("A", "B", "C"),
        )
        val gen = FakeGenerator { turn, k ->
            // A 点名 C；其余正常说话
            if (turn.speaker.name == "A") reply("A 第${k}句：${topics[k % topics.size]}", next = "C")
            else line(turn.speaker.name, k)
        }
        withTimeout(20_000) { orchestrator(store, gen).start(GroupRun(1), emptyList()).toList() }
        assertEquals(listOf("A", "C"), store.messages.filter { it.role == "assistant" }.take(2).map { it.senderName })
    }

    @Test
    fun `only one streaming bubble at a time`() = runTest {
        val store = FakeStore(
            conversation(6),
            members(GroupRole.HOST, GroupRole.MEMBER, GroupRole.MEMBER),
            companions("A", "B", "C"),
        )
        val orch = orchestrator(store, FakeGenerator { turn, k -> line(turn.speaker.name, k) })
        var seen = 0
        withTimeout(20_000) {
            orch.start(GroupRun(1), emptyList()).collect { e ->
                if (e is GroupEvent.StreamingStart) {
                    assertTrue("上一个气泡还没结束就开始了新的", orch.activeStreaming == 0L || orch.activeStreaming == e.companionId)
                    seen++
                }
            }
        }
        assertTrue(seen > 0)
    }

    @Test
    fun `interrupt during a round stops it early`() = runTest {
        val store = FakeStore(
            conversation(20),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("A", "B"),
        )
        val gen = FakeGenerator { turn, k ->
            delay(20)
            line(turn.speaker.name, k)
        }
        val orch = orchestrator(store, gen)
        val events = withTimeout(20_000) {
            val collected = mutableListOf<GroupEvent>()
            orch.start(GroupRun(1), emptyList()).collect { e ->
                collected += e
                if (e is GroupEvent.Message && collected.count { it is GroupEvent.Message } == 3) orch.interrupt(1)
            }
            collected
        }
        assertTrue(store.messages.count { it.role == "assistant" } < 20)
        val end = events.filterIsInstance<GroupEvent.RoundEnd>()
        assertTrue(end.isEmpty() || end.first().reason != StopReason.MAX_ROUNDS)
    }

    // ------------------------------------------------------------------ 收尾

    @Test
    fun `round end callback fires once with the last message`() = runTest {
        val store = FakeStore(
            conversation(2),
            members(GroupRole.HOST, GroupRole.MEMBER),
            companions("A", "B"),
        )
        val gen = FakeGenerator { turn, k -> line(turn.speaker.name, k) }
        var callbackCount = 0
        var lastText = ""
        var spoken = -1
        // 具名参数：现在构造函数的最后一个参数是 imageResolver，尾随 lambda 会被它吃掉
        val orch = GroupOrchestrator(
            store = store,
            providers = FakeProvider(endpoint),
            generator = gen,
            limits = GroupLimits(),
            onRoundEnd = { _, count, last ->
                callbackCount++
                spoken = count
                lastText = last?.content.orEmpty()
            },
        )
        withTimeout(20_000) { orch.start(GroupRun(1), emptyList()).toList() }
        assertEquals(1, callbackCount)
        assertEquals(2, spoken)
        assertTrue(lastText.contains("句："))
    }

    @Test
    fun `stop writes a system message`() = runTest {
        val store = FakeStore(
            conversation(12),
            members(GroupRole.HOST),
            companions("A"),
        )
        orchestrator(store, FakeGenerator { _, _ -> reply("hi") }).stop(1)
        assertEquals("system", store.messages.last().role)
        assertTrue(store.messages.last().content.contains("暂停"))
    }
}
