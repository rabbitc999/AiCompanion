package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.user.UserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「我的信息」里的昵称怎么进 prompt。
 *
 * 核心不变量只有一条：**昵称必须在可变区，绝不能出现在稳定 system 前缀里**。
 * 一旦漏进稳定区，用户改一次称呼，人设/规范/记忆的缓存前缀全部作废——
 * 云端按未命中价重算，本机模型的前缀复用也整段失效。
 */
class NicknamePromptTest {

    private fun companion() = CompanionEntity(
        name = "小雪",
        personalityJson = "{}",
        relationshipStage = "亲密",
    )

    @Test
    fun `昵称为空时不注入称呼块`() {
        val volatile = PromptAssembler.buildVolatileContext(companion(), emptyList(), emptyList())
        assertFalse(volatile.contains("【称呼】"))
    }

    @Test
    fun `昵称进入可变快照`() {
        val volatile = PromptAssembler.buildVolatileContext(
            companion(), emptyList(), emptyList(), false, "", "宝宝",
        )
        assertTrue(volatile.contains("【称呼】"))
        assertTrue(volatile.contains("「宝宝」"))
    }

    @Test
    fun `昵称不能出现在稳定 system prompt 里`() {
        val stable = PromptAssembler.buildStableSystemPrompt(companion(), false, "")
        assertFalse("稳定前缀被昵称污染了", stable.contains("宝宝"))
        // 旧的整体入口也一样：昵称只该出现在它自己的可变区
        val legacy = PromptAssembler.buildSystemPrompt(companion(), emptyList(), emptyList())
        assertFalse(legacy.contains("【称呼】"))
    }

    @Test
    fun `群聊可变区也带称呼`() {
        val volatile = PromptAssembler.buildGroupVolatilePrompt(
            companion(), emptyList(), emptyList(), "老王",
        )
        assertTrue(volatile.contains("「老王」"))
    }

    @Test
    fun `DshContext 把称呼放进动态快照而不是 system`() {
        val current = MessageEntity(id = 1, conversationId = 1, role = "user", content = "在吗")
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            userGender = "",
            userNickname = "宝宝",
            history = emptyList(),
            current = current,
        )
        assertFalse(plan.system.contains("宝宝"))
        assertTrue(plan.dynamicContext.contains("「宝宝」"))
        // 快照是一条 user 消息，内容就是「表头 + 可变区」
        val snapshot = plan.messages.last { it.role == "user" && it.content.contains("【称呼】") }
        assertEquals(plan.dynamicContext, snapshot.content)
        assertTrue(snapshot.content.startsWith(DshContext.CONTEXT_HEADER))
    }

    @Test
    fun `昵称清洗去掉换行、压掉连续空格并截断`() {
        assertEquals("小 笨蛋", UserPrefs.sanitize("  小\n\n笨蛋  "))
        assertEquals("老婆", UserPrefs.sanitize("老婆　　"))
        assertEquals(12, UserPrefs.sanitize("一二三四五六七八九十一二三四").length)
        assertEquals("", UserPrefs.sanitize("   "))
    }
}
