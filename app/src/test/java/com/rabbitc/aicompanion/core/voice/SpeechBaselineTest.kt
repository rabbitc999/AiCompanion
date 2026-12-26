package com.rabbitc.aicompanion.core.voice

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 播报基线：打开播报不补读已有消息，只读之后新到的回复。 */
class SpeechBaselineTest {

    private fun msg(id: Long, role: String, content: String = "内容$id") =
        MessageEntity(id = id, conversationId = 1L, role = role, content = content)

    private val history = listOf(msg(1, "user"), msg(2, "assistant"))

    @Test
    fun `empty first snapshot does not count as baseline`() {
        val baseline = SpeechBaseline()
        // 进聊天页的第一帧：StateFlow 初值，数据库还没查完
        assertNull(baseline.consume(emptyList()))
        // 历史到齐：不应该念最后一条
        val full = listOf(msg(1, "user"), msg(2, "assistant"), msg(3, "user"), msg(4, "assistant"))
        assertNull(baseline.consume(full))
    }

    @Test
    fun `new reply after history is spoken once`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(history)
        // 新回复到达
        val withReply = history + listOf(msg(3, "user"), msg(4, "assistant", "新回复"))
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
        baseline.consume(history)
        assertNull(baseline.consume(history + msg(3, "user")))
    }

    @Test
    fun `blank assistant content is not spoken`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(listOf(msg(1, "assistant")))
        assertNull(baseline.consume(listOf(msg(1, "assistant"), msg(2, "assistant", "  "))))
    }

    @Test
    fun `all new bubbles in one frame are returned for merged speech`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(history)
        // 连发的三条一起到达：全都要带回去拼起来播，不能只念最后一条
        val split = history + listOf(
            msg(3, "assistant", "第一段"),
            msg(4, "assistant", "第二段"),
            msg(5, "assistant", "第三段"),
        )
        assertEquals(listOf("第一段", "第二段", "第三段"), baseline.consumeAll(split))
        assertEquals(emptyList<String>(), baseline.consumeAll(split))
    }

    @Test
    fun `silence placeholder is not spoken`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(history)
        val withSilence = history + listOf(
            msg(3, "assistant", "${com.rabbitc.aicompanion.core.mood.MoodDirective.SILENCE_MARKER}|不想说话"),
        )
        assertEquals(emptyList<String>(), baseline.consumeAll(withSilence))
    }

    @Test
    fun `reply that arrived while muted is not spoken later`() {
        val baseline = SpeechBaseline()
        baseline.consume(emptyList())
        baseline.consume(history)
        // 播报关着时新回复到了：调用方拿不到「打开播报」的补读入口，基线只记已见
        val mutedReply = history + listOf(msg(3, "user"), msg(4, "assistant", "关着时到的"))
        assertEquals("关着时到的", baseline.consume(mutedReply))
        // 之后重新打开开关也只是再喂同一帧：不会当成新回复重播
        assertNull(baseline.consume(mutedReply))
        // 再下一条新回复才读
        val next = mutedReply + listOf(msg(5, "user"), msg(6, "assistant", "之后的新回复"))
        assertEquals("之后的新回复", baseline.consume(next))
    }
}
