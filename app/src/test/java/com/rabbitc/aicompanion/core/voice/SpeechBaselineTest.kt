package com.rabbitc.aicompanion.core.voice

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 播报基线：进聊天页不能补读历史，只读新到的回复。 */
class SpeechBaselineTest {

    private fun msg(id: Long, role: String, content: String = "内容$id") =
        MessageEntity(id = id, conversationId = 1L, role = role, content = content)

    @Test
    fun `empty first snapshot does not count as baseline`() {
        val baseline = SpeechBaseline()
        // 进聊天页的第一帧：StateFlow 初值，数据库还没查完
        assertNull(baseline.consume(emptyList()))
        // 历史到齐：不应该念最后一条
        val history = listOf(msg(1, "user"), msg(2, "assistant"), msg(3, "user"), msg(4, "assistant"))
        assertNull(baseline.consume(history))
    }

    @Test
    fun `new reply after history is spoken once`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(listOf(msg(1, "user"), msg(2, "assistant")))
        // 新回复到达
        val withReply = listOf(msg(1, "user"), msg(2, "assistant"), msg(3, "user"), msg(4, "assistant", "新回复"))
        assertEquals("新回复", baseline.consume(withReply))
        // 同一批消息再推一次（重组、重绘）不重复念
        assertNull(baseline.consume(withReply))
    }

    @Test
    fun `first reply in an empty chat is spoken`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.startFresh() // 空会话里发出第一条
        val withReply = listOf(msg(1, "user"), msg(2, "assistant", "第一句"))
        assertEquals("第一句", baseline.consume(withReply))
    }

    @Test
    fun `user message alone does not trigger speech`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(listOf(msg(1, "user"), msg(2, "assistant")))
        assertNull(baseline.consume(listOf(msg(1, "user"), msg(2, "assistant"), msg(3, "user"))))
    }

    @Test
    fun `blank assistant content is not spoken`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(listOf(msg(1, "assistant")))
        assertNull(baseline.consume(listOf(msg(1, "assistant"), msg(2, "assistant", "  "))))
    }
}
