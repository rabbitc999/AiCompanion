package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.forward.ForwardSummarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 转发背景的「用完即弃」：它只能活在**这一次的 messages** 里。
 *
 * DshContext 不写数据库，所以「不落历史」这件事在这里的表现就是：
 * extraContext 只作为一条独立 user 消息出现，下一轮调用不带它就没有了。
 */
class ForwardContextTest {

    private fun companion() = CompanionEntity(
        name = "小雪",
        personalityJson = "{}",
        relationshipStage = "亲密",
    )

    private fun msg(id: Long, role: String, content: String) = MessageEntity(
        id = id, conversationId = 1, role = role, content = content, createdAt = id * 1000L,
    )

    private fun digest() = ForwardSummarizer.Digest(
        people = "用户和另一个人",
        relationship = "朋友",
        events = "他们聊了周末安排",
    ).render("和某人的会话")

    @Test
    fun `背景作为独立 user 消息插在当前消息之前`() {
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = listOf(msg(1, "user", "上一条"), msg(2, "assistant", "嗯")),
            current = msg(3, "user", "看下背景"),
            extraContext = digest(),
        )
        val roles = plan.messages.map { it.role }
        assertEquals("system", roles.first())
        assertEquals("user", roles.last())
        val background = plan.messages.last { it.content.contains("【用户带来的背景") }
        assertTrue(background.content.contains("你不在场"))
        assertTrue(background.content.contains("和某人的会话"))
        // 背景必须在当前消息之前，不能排在最后——排在最后就成了「用户刚说的话」
        assertTrue(plan.messages.indexOf(background) < plan.messages.size - 1)
    }

    @Test
    fun `不传 extraContext 时完全不出现背景`() {
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = emptyList(),
            current = msg(3, "user", "你好"),
        )
        assertFalse(plan.messages.any { it.content.contains("你不在场") })
    }

    @Test
    fun `背景不污染 system 与动态快照`() {
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = emptyList(),
            current = msg(3, "user", "你好"),
            extraContext = digest(),
        )
        assertFalse(plan.system.contains("用户和另一个人"))
        assertFalse(plan.dynamicContext.contains("用户和另一个人"))
    }

    @Test
    fun `背景字数计入预算`() {
        val history = (1..16).map { i ->
            msg(i.toLong(), if (i % 2 == 1) "user" else "assistant", "第 $i 条：" + "内容".repeat(50))
        }
        val bigBackground = ForwardSummarizer.Digest("", "", "背景".repeat(2000)).render("来源")
        val base = DshContext.assemble(
            companion = companion(), memories = emptyList(), insights = emptyList(),
            relationLocked = false, history = history, current = msg(100, "user", "看"),
            maxContextChars = 3000,
        )
        val withBg = DshContext.assemble(
            companion = companion(), memories = emptyList(), insights = emptyList(),
            relationLocked = false, history = history, current = msg(100, "user", "看"),
            extraContext = bigBackground, maxContextChars = 3000,
        )
        assertTrue("背景应挤掉历史：${base.includedTurns} → ${withBg.includedTurns}",
            withBg.includedTurns < base.includedTurns)
    }
}
