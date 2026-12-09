package com.rabbitc.aicompanion.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 草稿：key 分区、空判断、会话列表预览文案。纯逻辑，不碰 Android。 */
class ChatDraftsTest {

    @Test
    fun `single and group drafts use different key spaces`() {
        assertEquals("s_12", ChatDrafts.singleKey(12))
        assertEquals("g_12", ChatDrafts.groupKey(12))
        assertFalse(ChatDrafts.singleKey(12) == ChatDrafts.groupKey(12))
    }

    @Test
    fun `empty draft is detected`() {
        assertTrue(ChatDrafts.Draft("", emptyList()).isEmpty)
        assertTrue(ChatDrafts.Draft("  ", emptyList()).isEmpty)
        assertFalse(ChatDrafts.Draft("在吗", emptyList()).isEmpty)
        assertFalse(ChatDrafts.Draft("", listOf(ChatDrafts.DraftAttachment(1, "/tmp/a.jpg"))).isEmpty)
    }

    @Test
    fun `preview prefers text over attachments`() {
        val draft = ChatDrafts.Draft(
            "明天见\n别迟到",
            listOf(ChatDrafts.DraftAttachment(1, "/tmp/a.jpg")),
        )
        assertEquals("明天见 别迟到", draft.preview)
    }

    @Test
    fun `preview describes images and files when no text`() {
        val twoImages = ChatDrafts.Draft(
            "",
            listOf(
                ChatDrafts.DraftAttachment(1, "/a.jpg"),
                ChatDrafts.DraftAttachment(2, "/b.jpg"),
            ),
        )
        assertEquals("[2 张图片]", twoImages.preview)

        val mixed = ChatDrafts.Draft(
            "",
            listOf(
                ChatDrafts.DraftAttachment(1, "/a.jpg"),
                ChatDrafts.DraftAttachment(2, "/简历.pdf", name = "简历.pdf"),
            ),
        )
        assertEquals("[图片] [文件: 简历.pdf]", mixed.preview)
    }
}
