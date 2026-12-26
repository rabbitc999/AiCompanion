package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.mood.MoodDirective
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 沉默占位是本地协议，不能当台词进模型上下文。 */
class SilenceContextTest {

    @Test
    fun `只有沉默回复的轮次不算完整轮`() {
        val history = listOf(
            MessageEntity(id = 1, conversationId = 1, role = "user", content = "zai"),
            MessageEntity(id = 2, conversationId = 1, role = "assistant", content = MoodDirective.SILENCE_MARKER),
        )
        assertTrue(DshContext.completeTurns(history, null).isEmpty())
    }

    @Test
    fun `正常回复仍然算完整轮`() {
        val history = listOf(
            MessageEntity(id = 1, conversationId = 1, role = "user", content = "zai"),
            MessageEntity(id = 2, conversationId = 1, role = "assistant", content = "我在"),
        )
        assertEquals(1, DshContext.completeTurns(history, null).size)
    }
}
