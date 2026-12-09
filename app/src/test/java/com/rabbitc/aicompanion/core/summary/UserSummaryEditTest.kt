package com.rabbitc.aicompanion.core.summary

import org.junit.Assert.assertEquals
import org.junit.Test

/** 用户亲手改写 / 删除摘要：文本怎么落库、游标为什么不能动。 */
class UserSummaryEditTest {

    @Test
    fun `edit keeps the cursor and the user's own formatting`() {
        val raw = "  \n用户喜欢猫。\n- 养了一只橘猫\n  "
        val write = UserSummaryEdit.edit(raw, cursor = 28)
        assertEquals("用户喜欢猫。\n- 养了一只橘猫", write.text)
        assertEquals(28, write.cursor)
    }

    @Test
    fun `edit caps at the same token limit as AI summaries`() {
        val write = UserSummaryEdit.edit("字".repeat(SingleChatSummarizer.SUMMARY_LIMIT * 3), cursor = 7)
        assertEquals(SingleChatSummarizer.SUMMARY_LIMIT, TokenEstimator.count(write.text))
        assertEquals(7, write.cursor)
    }

    @Test
    fun `clear empties the text but keeps the cursor so old chats do not come back`() {
        // 关键回归：游标清零会让下一次滚动把窗口外的旧对话重新摘要，刚忘的事又想起来
        val write = UserSummaryEdit.clear(cursor = 36)
        assertEquals("", write.text)
        assertEquals(36, write.cursor)
    }
}
