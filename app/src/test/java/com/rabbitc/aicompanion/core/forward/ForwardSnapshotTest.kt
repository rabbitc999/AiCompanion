package com.rabbitc.aicompanion.core.forward

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.voice.SpeechText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 转发聊天记录：快照编解码 / 占位口径 / 转成可读文本后进 prompt。 */
class ForwardSnapshotTest {

    private val items = listOf(
        ForwardItem("我", true, 1000L, "然后你可以参考一下这个方案", hasImage = true),
        ForwardItem("小圆", false, 2000L, "👌"),
        ForwardItem("我", true, 3000L, "", hasFile = true),
        ForwardItem("小圆", false, 4000L, "", hasRecord = true),
    )

    @Test
    fun `encode decode roundtrip`() {
        val snapshot = ForwardSnapshot(ForwardSnapshot.GROUP_TITLE, true, items)
        val encoded = ForwardSnapshot.encode(snapshot)
        assertTrue(encoded.startsWith("[[FORWARD]]"))
        assertEquals(snapshot, ForwardSnapshot.decode(encoded))
    }

    @Test
    fun `non forward content is not decoded`() {
        assertNull(ForwardSnapshot.decode("普通消息"))
        assertNull(ForwardSnapshot.decode("[[FORWARD]]{bad json"))
        assertFalse(ForwardSnapshot.isForward("[[FORWARD]"))
    }

    @Test
    fun `preview uses placeholders without copying binaries`() {
        val line = items[0].previewLine()
        assertTrue(line.contains("[图片]"))
        assertTrue(line.contains("然后你可以参考一下这个方案"))
        assertTrue(items[2].previewLine().contains("[文件]"))
        assertTrue(items[3].previewLine().contains("[记录]"))
    }

    @Test
    fun `single title only includes other name`() {
        assertEquals("与憨憨的聊天记录", ForwardSnapshot.singleTitle("憨憨"))
        assertEquals("群聊的聊天记录", ForwardSnapshot.GROUP_TITLE)
    }

    @Test
    fun `chat list preview shows title not raw json`() {
        val snapshot = ForwardSnapshot(ForwardSnapshot.singleTitle("憨憨"), false, items)
        val preview = SpeechText.preview(ForwardSnapshot.encode(snapshot))
        assertTrue(preview.startsWith("[记录]"))
        assertTrue(preview.contains("与憨憨的聊天记录"))
        assertFalse(preview.contains("[[FORWARD]]"))
    }

    @Test
    fun `promptText carries title sender body and attachment placeholders`() {
        val text = ForwardSnapshot(ForwardSnapshot.GROUP_TITLE, true, items).promptText()
        assertTrue(text.startsWith("【聊天记录：群聊的聊天记录】"))
        assertTrue(text.contains("然后你可以参考一下这个方案"))
        assertTrue(text.contains("小圆"))
        assertTrue(text.contains("[图片]"))
        assertTrue(text.contains("[文件]"))
        assertTrue(text.contains("[记录]"))
        assertTrue(text.endsWith("【聊天记录结束】"))
        assertFalse("裸 JSON 绝不能进 prompt", text.contains("[[FORWARD]]"))
    }

    @Test
    fun `promptText caps item count and total chars`() {
        val many = (1..50).map { ForwardItem("我", true, 1000L + it, "第${it}条") }
        val snapshot = ForwardSnapshot(ForwardSnapshot.GROUP_TITLE, true, many)
        val capped = snapshot.promptText(limit = 5, maxChars = 10_000)
        assertTrue(capped.contains("后面还有 45 条，这里省略了"))
        assertFalse("超出条数的正文不能出现", capped.contains("第6条"))

        val truncated = snapshot.promptText(limit = 50, maxChars = 100)
        assertTrue(truncated.contains("记录过长，已截断"))
        assertTrue("截断也要有结束标记", truncated.endsWith("【聊天记录结束】"))
    }

    @Test
    fun `forward in a complete turn becomes readable prompt material`() {
        val companion = CompanionEntity(id = 1, name = "憨憨")
        val user = MessageEntity(id = 1, conversationId = 1, role = "user", content = "你好", createdAt = 1000L)
        val forward = MessageEntity(
            id = 3,
            conversationId = 1,
            role = ForwardSnapshot.ROLE,
            content = ForwardSnapshot.encode(ForwardSnapshot(ForwardSnapshot.GROUP_TITLE, true, items)),
            createdAt = 2000L,
        )
        val reply = MessageEntity(id = 2, conversationId = 1, role = "assistant", content = "你好呀", createdAt = 3000L)
        val plan = DshContext.assemble(
            companion = companion,
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = listOf(user, forward, reply),
            current = null,
        )
        val prompt = plan.messages.joinToString("\n") { it.content }
        assertTrue(prompt.contains("【聊天记录：群聊的聊天记录】"))
        assertTrue(prompt.contains("然后你可以参考一下这个方案"))
        assertTrue(prompt.contains("[图片]"))
        assertFalse("裸 JSON 绝不能进 prompt", prompt.contains("[[FORWARD]]"))
        assertEquals(1, plan.includedTurns)
    }

    @Test
    fun `forward right before the question is injected into the current turn`() {
        val companion = CompanionEntity(id = 1, name = "憨憨")
        val forward = MessageEntity(
            id = 1,
            conversationId = 1,
            role = ForwardSnapshot.ROLE,
            content = ForwardSnapshot.encode(ForwardSnapshot(ForwardSnapshot.singleTitle("小圆"), false, items)),
            createdAt = 10_000L,
        )
        val current = MessageEntity(id = 2, conversationId = 1, role = "user", content = "帮我看看这段", createdAt = 20_000L)
        val plan = DshContext.assemble(
            companion = companion,
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = listOf(forward),
            current = current,
        )
        val last = plan.messages.last().content
        assertTrue(last.contains("【聊天记录：与小圆的聊天记录】"))
        assertTrue(last.contains("帮我看看这段"))
        assertTrue("记录要排在问题前面", last.indexOf("聊天记录") < last.indexOf("帮我看看这段"))
        assertFalse(last.contains("[[FORWARD]]"))
        assertEquals("没有回复的转发不该单独成完整轮", 0, plan.includedTurns)
    }

    @Test
    fun `old forward is not duplicated into the current turn`() {
        val companion = CompanionEntity(id = 1, name = "憨憨")
        val forward = MessageEntity(
            id = 1,
            conversationId = 1,
            role = ForwardSnapshot.ROLE,
            content = ForwardSnapshot.encode(ForwardSnapshot(ForwardSnapshot.GROUP_TITLE, true, items)),
            createdAt = 1_000L,
        )
        val current = MessageEntity(id = 2, conversationId = 1, role = "user", content = "你好", createdAt = 200_000L)
        val plan = DshContext.assemble(
            companion = companion,
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = listOf(forward),
            current = current,
        )
        assertEquals("你好", plan.messages.last().content)
    }
}
