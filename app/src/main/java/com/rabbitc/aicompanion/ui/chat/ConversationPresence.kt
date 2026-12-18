package com.rabbitc.aicompanion.ui.chat

/**
 * 当前用户正在看的会话。
 *
 * 只用来决定「这条新消息要不要算未读 / 要不要发通知」，不落库。
 * 聊天页 onResume 置位、onPause 清空；后台 Worker 和 ChatViewModel 都读它。
 */
object ConversationPresence {

    @Volatile
    private var singleCompanionId: Long = 0L

    fun enterSingle(companionId: Long) {
        singleCompanionId = companionId
    }

    fun leave(companionId: Long) {
        if (singleCompanionId == companionId) clear()
    }

    fun clear() {
        singleCompanionId = 0L
    }

    fun isShowingSingle(companionId: Long): Boolean =
        singleCompanionId != 0L && singleCompanionId == companionId
}
