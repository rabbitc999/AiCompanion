package com.rabbitc.aicompanion.core.voice

import com.rabbitc.aicompanion.core.data.db.MessageEntity

/**
 * 决定「新到的 AI 回复要不要朗读」。
 *
 * 单独抽出来是因为这里有个很容易再犯的坑：聊天页的 `messages` 是 `StateFlow`，
 * 初值是空列表——进聊天页会先收到一帧空的，那会儿数据库还没查完。
 * 如果拿这一帧当基线，真实历史一到就变成「有新消息」，会把最后一条整段念出来，
 * 表现就是**点进聊天 / 点角色列表就自动播报**。
 *
 * 规则：
 * - 基线只在拿到**非空**快照时确定，历史一律不补读；
 * - 空会话里发出第一条时调 [startFresh]，回来的第一条回复要读。
 */
class SpeechBaseline {

    private var lastSpokenId = 0L
    private var baselineSet = false

    /** 空会话里刚发出第一条：没有历史可当基线，回过来这条要读。 */
    fun startFresh() {
        lastSpokenId = 0L
        baselineSet = true
    }

    /**
     * 喂一帧消息列表，返回这帧里**该朗读**的最新一条 assistant 正文；不需要读就返回 null。
     *
     * 读不读的判断放在这里，调用方只负责「拿到文本就播」。
     */
    fun consume(messages: List<MessageEntity>): String? {
        val newest = messages.filter { it.role == "assistant" }.maxOfOrNull { it.id } ?: 0L
        if (!baselineSet) {
            if (messages.isEmpty()) return null
            lastSpokenId = newest
            baselineSet = true
            return null
        }
        if (newest <= lastSpokenId) return null
        val fresh = messages.lastOrNull { m ->
            m.role == "assistant" && m.id > lastSpokenId && m.content.isNotBlank()
        }
        lastSpokenId = newest
        return fresh?.content
    }
}
