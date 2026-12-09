package com.rabbitc.aicompanion.core.summary

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 重复轮折叠：相似判定、输入/输出折叠，以及排比句保护。 */
class RepeatFolderTest {

    @Test
    fun `near duplicate sentences are similar but parallel clauses are not`() {
        assertTrue(RepeatFolder.similar("Ta想去光明区", "Ta想去光明区玩"))
        // 排比：同一前缀 + 不同尾部，不能当重复，否则「带伞/吃热的」会被并掉
        assertFalse(RepeatFolder.similar("记得带伞和吃热的", "记得带伞和别淋雨"))
        // 长度差太大：从长句里截一小截不该判重复
        assertFalse(RepeatFolder.similar("她想去光明区", "她想去光明区但是后来又说改去别的地方了"))
    }

    @Test
    fun `foldSentences keeps the fullest copy and merges the rest`() {
        val result = RepeatFolder.foldSentences("Ta想去光明区。Ta想去光明区玩。Ta想去光明区。")
        assertEquals("Ta想去光明区玩。", result.text)
        assertEquals(2, result.merged)
    }

    @Test
    fun `foldSentences strips structure labels before comparing`() {
        // 两句正文相同、标签不同：剥掉「当前仍成立：/过往：」后才能判为重复
        val result = RepeatFolder.foldSentences("当前仍成立：Ta想去光明区玩。过往：Ta想去光明区玩。")
        assertEquals("当前仍成立：Ta想去光明区玩。", result.text)
        assertEquals(1, result.merged)
    }

    @Test
    fun `foldTranscript merges same-role repeats and keeps different roles`() {
        val text = listOf(
            "Ta：Ta想去光明区",
            "Ta：Ta想去光明区玩",
            "你：记得带伞和吃热的",
            "Ta：Ta想去光明区",
            "你：记得带伞和别淋雨",
        ).joinToString("\n")
        val result = RepeatFolder.foldTranscript(text)
        assertEquals(2, result.merged)
        assertEquals(
            listOf("Ta：Ta想去光明区玩", "你：记得带伞和吃热的", "你：记得带伞和别淋雨"),
            result.text.lines(),
        )
    }

    @Test
    fun `sanitize folds repeated sentences on output`() {
        val raw = "Ta想去光明区。Ta想去光明区玩。Ta想去光明区。"
        assertEquals("Ta想去光明区玩。", SingleChatSummarizer.sanitize(raw))
    }

    @Test
    fun `transcript folds repeated user lines on input`() {
        val messages = listOf(
            MessageEntity(id = 1, conversationId = 1L, role = "user", content = "我想去光明区玩"),
            MessageEntity(id = 2, conversationId = 1L, role = "user", content = "我想去光明区玩呀"),
        )
        val text = SingleChatSummarizer.transcript(messages)
        assertEquals("Ta：我想去光明区玩呀", text)
    }
}
