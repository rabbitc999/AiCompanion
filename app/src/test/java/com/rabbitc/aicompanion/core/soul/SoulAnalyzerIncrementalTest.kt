package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 灵魂画像增量更新的 prompt 口径。
 *
 * 锁两件事：已有画像和新记忆要真的进请求；模型输出的非法维度要被丢掉。
 */
class SoulAnalyzerIncrementalTest {

    private fun message(id: Long, role: String, content: String) = MessageEntity(
        id = id,
        conversationId = 1,
        role = role,
        content = content,
    )

    @Test
    fun `incremental prompt carries portrait memories and rules`() {
        val prompt = SoulAnalyzer.buildIncrementalPrompt(
            existing = listOf(
                SoulInsightEntity(companionId = 1, dimension = "沟通方式", description = "说话直接"),
            ),
            recentMessages = listOf(
                message(11, "user", "我最近在学吉他"),
                message(12, "assistant", "练得怎么样？"),
            ),
            newMemories = listOf("用户在学吉他"),
        )
        val user = prompt.last().content

        assertTrue(user.contains("沟通方式：说话直接"))
        assertTrue(user.contains("用户在学吉他"))
        assertTrue(user.contains("消息id=11"))
        assertTrue(prompt.first().content.contains("只输出这轮对话带来变化的维度"))
        assertTrue(prompt.first().content.contains("不超过 60 字"))
        assertTrue(prompt.first().content.contains("同一件事只放进一个最贴切的维度"))
    }

    @Test
    fun `parse keeps only known dimensions`() {
        val raw = """
            [
              {"dimension":"沟通方式","description":"倾向于直接表达","evidence":[1],"confidence":0.7},
              {"dimension":"不存在的维度","description":"应该被丢掉","evidence":[1],"confidence":0.9}
            ]
        """.trimIndent()

        val parsed = SoulAnalyzer.parse(raw)

        assertEquals(1, parsed.size)
        assertEquals("沟通方式", parsed.first().dimension)
    }
}
