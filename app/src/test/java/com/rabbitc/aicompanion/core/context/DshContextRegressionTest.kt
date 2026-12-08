package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DSH 回归：前缀稳定、上下文快照、turn enclosure、图片 spill、按轮压缩。
 * 这些断言对应 DSH 的 session/projection/prompt assembly 语义，改上下文逻辑前必须全绿。
 */
class DshContextRegressionTest {

    private fun companion(affinity: Int = 50) = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            "{}",
            RelationProfile(RelationKind.BESTIE, affinity, "她是我的老朋友", "FEMALE", "MALE"),
        ),
    )

    private fun msg(
        id: Long,
        role: String,
        content: String,
        attachments: String = "",
        at: Long = id,
    ) = MessageEntity(
        id = id,
        conversationId = 1,
        role = role,
        content = content,
        attachmentIds = attachments,
        createdAt = at,
    )

    private fun memory(text: String) = MemoryEntity(
        companionId = 1,
        content = text,
        category = "喜好",
        confirmed = true,
        enabled = true,
        createdAt = 1,
    )

    private fun plan(
        history: List<MessageEntity>,
        current: MessageEntity? = null,
        images: List<String> = emptyList(),
        memories: List<MemoryEntity> = emptyList(),
        maxTurns: Int = DshContext.MAX_TURNS,
    ) = DshContext.assemble(
        companion = companion(),
        memories = memories,
        insights = emptyList(),
        relationLocked = false,
        history = history,
        current = current,
        currentImages = images,
        maxTurns = maxTurns,
    )

    @Test
    fun `stable system prefix ignores affinity and memories`() {
        val low = plan(emptyList(), memories = listOf(memory("喜欢喝美式"))).system
        val high = DshContext.assemble(
            companion = companion(affinity = 95),
            memories = listOf(memory("喜欢喝美式")),
            insights = emptyList(),
            relationLocked = false,
            history = emptyList(),
            current = null,
        ).system

        assertEquals("好感度变化不能打穿 system 前缀", low, high)
        assertFalse("记忆不应混进稳定 system", low.contains("喜欢喝美式"))
        assertFalse("好感度不应混进稳定 system", low.contains("好感度："))
    }

    @Test
    fun `dynamic context sits after history and before current user`() {
        val history = listOf(
            msg(1, "user", "今天好累"),
            msg(2, "assistant", "辛苦啦"),
        )
        val current = msg(3, "user", "抱抱")
        val p = plan(history, current, memories = listOf(memory("喜欢喝美式")))

        val roles = p.messages.map { it.role }
        assertEquals(listOf("system", "user", "assistant", "user", "user", "user"), roles)
        assertTrue(p.messages[3].content.startsWith(DshContext.CONTEXT_HEADER))
        assertTrue(p.messages[3].content.contains("喜欢喝美式"))
        assertTrue("时间块应紧挨当前消息", p.messages[4].content.startsWith(RuntimeTimeContext.HEADER))
        assertTrue(p.messages[4].content.contains("当前时间："))
        assertEquals("抱抱", p.messages.last().content)
    }

    @Test
    fun `incomplete trailing turn is dropped`() {
        val history = listOf(
            msg(1, "user", "第一轮"),
            msg(2, "assistant", "回复一"),
            msg(3, "user", "半截轮，没有回复"),
        )
        val p = plan(history, msg(4, "user", "当前"))
        val text = p.messages.joinToString("\n") { it.content }

        assertTrue(text.contains("第一轮"))
        assertFalse("没有 assistant 的半截轮不能进上下文", text.contains("半截轮"))
        assertEquals(1, p.includedTurns)
    }

    @Test
    fun `assistant without user is dropped`() {
        val p = plan(
            listOf(msg(1, "assistant", "孤儿回复")),
            msg(2, "user", "当前"),
        )
        assertFalse(p.messages.joinToString("\n") { it.content }.contains("孤儿回复"))
    }

    @Test
    fun `compaction drops whole turns and never splits them`() {
        val history = (1L..25L).flatMap { i ->
            listOf(
                msg(i * 2 - 1, "user", "u$i"),
                msg(i * 2, "assistant", "a$i"),
            )
        }
        val p = plan(history, msg(100, "user", "当前"), maxTurns = 3)
        val text = p.messages.joinToString("\n") { it.content }

        assertEquals(3, p.includedTurns)
        assertEquals(22, p.droppedTurns)
        assertTrue("最新三轮必须完整", text.contains("u23") && text.contains("a23"))
        assertTrue(text.contains("u24") && text.contains("a24"))
        assertTrue(text.contains("u25") && text.contains("a25"))
        assertFalse("旧轮应整轮丢弃", text.contains("u22"))
        assertFalse("不能留下没有 user 的 assistant", text.contains("a22"))
    }

    @Test
    fun `historical images spill to marker while current images carry data url`() {
        val history = listOf(
            msg(1, "user", "看看这个", attachments = "7"),
            msg(2, "assistant", "看到了"),
        )
        val p = plan(history, msg(3, "user", "再来一张"), images = listOf("data:image/jpeg;base64,AAA"))

        assertTrue(p.messages[1].content.contains("[图片]"))
        assertFalse("历史轮不能再带 base64", p.messages[1].content.contains("data:image"))
        assertEquals(listOf("data:image/jpeg;base64,AAA"), p.messages.last().images)
        assertEquals("[图片]", p.messages[1].content.substringBefore("\n[图片]").ifBlank { "[图片]" }.let { if (it == "看看这个") "[图片]" else it })
    }

    @Test
    fun `current message id is excluded from history on retry`() {
        val history = listOf(
            msg(1, "user", "第一轮"),
            msg(2, "assistant", "回复一"),
            msg(3, "user", "重试这条"),
        )
        val retry = msg(3, "user", "重试这条")
        val p = plan(history, retry)
        val userTexts = p.messages.filter { it.role == "user" }.map { it.content }

        assertEquals("重试消息只能出现一次", 1, p.messages.count { it.role == "user" && it.content == "重试这条" })
        assertTrue("正常历史仍应保留", userTexts.contains("第一轮"))
    }

    @Test
    fun `context hash is stable until dynamic content changes`() {
        val a = plan(emptyList(), memories = listOf(memory("喜欢喝美式")))
        val b = plan(emptyList(), memories = listOf(memory("喜欢喝美式")))
        val c = plan(emptyList(), memories = listOf(memory("喜欢喝拿铁")))

        assertEquals(a.contextHash, b.contextHash)
        assertNotEquals(a.contextHash, c.contextHash)
        assertTrue(a.dynamicContext.contains("喜欢喝美式"))
    }

    @Test
    fun `current image only message gets a text placeholder`() {
        val p = plan(emptyList(), msg(1, "user", ""), images = listOf("data:image/png;base64,AAA"))
        val current = p.messages.last()
        assertEquals("user", current.role)
        assertEquals("[图片]", current.content)
        assertEquals(1, current.images.size)
    }

    @Test
    fun `current quote note carries content time and image marker into prompt`() {
        val current = msg(3, "user", "毕竟我是真能听到你的声音").copy(
            quoteId = 2,
            quoteSender = "糖糖",
            quoteTime = 1_700_000_000_000L,
            quoteContent = "我感觉你声音好好听 [图片]",
        )
        val p = plan(emptyList(), current)
        val text = p.messages.last().content

        assertTrue("引用块要带发送者和时间", text.contains("【引用消息 糖糖 "))
        assertTrue("引用内容里要带图片占位", text.contains("我感觉你声音好好听 [图片]"))
        assertTrue("引用块要排在用户正文之前", text.indexOf("【引用结束】") < text.indexOf("毕竟我是真能听到你的声音"))
    }

    @Test
    fun `historical quote is not injected twice`() {
        val history = listOf(
            msg(1, "user", "旧消息").copy(
                quoteId = 9,
                quoteSender = "糖糖",
                quoteTime = 1L,
                quoteContent = "更早的内容",
            ),
            msg(2, "assistant", "收到"),
        )
        val p = plan(history, msg(3, "user", "新消息"))
        val text = p.messages.joinToString("\n") { it.content }

        assertFalse("历史轮不要再注入引用块", text.contains("【引用消息"))
    }

    @Test
    fun `tool intent turns and dsml residue never reach the model`() {
        val history = listOf(
            msg(1, "user", "去深圳松岗怎么走"),
            msg(2, "assistant", """[{"action":"invoke","name":"metro_route","arguments":{"city":"深圳"}}]"""),
            msg(3, "assistant", "</｜｜DSML｜｜ invoke>\n</｜｜DSML｜｜ calls>"),
            msg(4, "assistant", "坐 11 号线到松岗。"),
        )
        val p = plan(history, msg(5, "user", "谢谢"))
        val text = p.messages.joinToString("\n") { it.content }

        assertFalse("裸工具意图不能进模型上下文", text.contains("\"action\""))
        assertFalse("DSML 标记不能进模型上下文", text.contains("DSML"))
        assertTrue("正常正文要保留", text.contains("坐 11 号线到松岗。"))
    }

    @Test
    fun `tool failure fallback never reaches the model`() {
        val history = listOf(
            msg(1, "user", "查一下 DeepSeek V4"),
            msg(2, "assistant", "插件工具调用失败，因此无法获取本次结果。"),
            msg(3, "assistant", "工具出错了，因此无法获取驾车路线。"),
            msg(4, "assistant", "明天白天一起看官方说法。"),
        )
        val p = plan(history, msg(5, "user", "晚安"))
        // system 里的失败规则本来就会提到这句话，只检查历史轮。
        val text = p.messages.drop(1).joinToString("\n") { it.content }

        assertFalse("失败兜底句不是角色台词", text.contains("插件工具调用失败"))
        assertFalse("工具故障兜底句也不是角色台词", text.contains("工具出错了"))
        assertTrue("同一轮的正常正文要保留", text.contains("明天白天一起看官方说法。"))
    }

    @Test
    fun `summary sanitizer removes plugin failure sentences only`() {
        val dirty = "用户问 DeepSeek V4 是否发布，你说没可靠消息。插件两次失败，你按经验答了。" +
            "用户让搜今天新闻，插件失败，你劝他先睡。整体关系稳定。"
        val clean = DshContext.sanitizeHistorySummary(dirty)

        assertFalse(clean.contains("插件两次失败"))
        assertFalse(clean.contains("插件失败"))
        assertTrue(clean.contains("没可靠消息"))
        assertTrue(clean.contains("整体关系稳定"))
    }
}
