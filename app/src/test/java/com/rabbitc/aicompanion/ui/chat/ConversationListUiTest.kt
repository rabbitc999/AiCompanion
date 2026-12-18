package com.rabbitc.aicompanion.ui.chat

import com.rabbitc.aicompanion.core.data.db.ChatListRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationListUiTest {

    @Test
    fun `隐藏会话聚合未读数并且排在最末尾`() {
        val single = ConversationRow.Single(
            ChatListRow(
                companionId = 1L,
                companionName = "小兔",
                relationshipStage = "亲密",
                avatarRef = null,
                conversationId = 10L,
                updatedAt = 100L,
                lastMessage = "在吗",
                unreadCount = 2,
                hidden = true,
            ),
        )
        val hidden = ConversationRow.Hidden(listOf(single))

        assertEquals(2, hidden.unreadCount)
        assertFalse(hidden.pinned)
        assertTrue(hidden.sortTime < single.sortTime)
    }

    @Test
    fun `当前会话跟踪只在对应聊天页返回真`() {
        ConversationPresence.clear()
        assertFalse(ConversationPresence.isShowingSingle(1L))

        ConversationPresence.enterSingle(1L)
        assertTrue(ConversationPresence.isShowingSingle(1L))
        assertFalse(ConversationPresence.isShowingSingle(2L))

        ConversationPresence.clear()
        assertFalse(ConversationPresence.isShowingSingle(1L))
    }
}
