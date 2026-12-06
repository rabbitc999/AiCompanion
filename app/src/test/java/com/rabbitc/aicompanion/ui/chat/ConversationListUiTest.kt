package com.rabbitc.aicompanion.ui.chat

import com.rabbitc.aicompanion.core.data.db.ChatListRow
import com.rabbitc.aicompanion.core.data.db.GroupListRow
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
        val group = ConversationRow.Group(
            GroupListRow(
                conversationId = 20L,
                title = "群聊",
                avatarPath = "",
                updatedAt = 90L,
                memberCount = 2,
                lastMessage = "哈哈",
                lastSenderName = "小兔",
                unreadCount = 3,
                hidden = true,
            ),
        )
        val hidden = ConversationRow.Hidden(listOf(single, group))

        assertEquals(5, hidden.unreadCount)
        assertFalse(hidden.pinned)
        assertTrue(hidden.sortTime < single.sortTime)
        assertTrue(hidden.sortTime < group.sortTime)
    }

    @Test
    fun `当前会话跟踪只在对应聊天页返回真`() {
        ConversationPresence.clear()
        assertFalse(ConversationPresence.isShowingSingle(1L))
        assertFalse(ConversationPresence.isShowingGroup(2L))

        ConversationPresence.enterSingle(1L)
        assertTrue(ConversationPresence.isShowingSingle(1L))
        assertFalse(ConversationPresence.isShowingSingle(2L))
        assertFalse(ConversationPresence.isShowingGroup(2L))

        ConversationPresence.enterGroup(2L)
        assertFalse(ConversationPresence.isShowingSingle(1L))
        assertTrue(ConversationPresence.isShowingGroup(2L))

        ConversationPresence.clear()
        assertFalse(ConversationPresence.isShowingGroup(2L))
    }
}
