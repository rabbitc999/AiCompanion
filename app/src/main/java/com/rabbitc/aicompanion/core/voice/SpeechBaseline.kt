package com.rabbitc.aicompanion.core.voice

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.mood.MoodDirective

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
 * - 打开声音图标只是打开开关，**不朗读任何已有消息**，之后 [consume] 给出的新回复才读；
 * - 空会话里发出第一条时调 [startFresh]，回来的第一条回复要读。
 */
class SpeechBaseline {

    /** 最近一次在消息列表里看到的最大 assistant id，用来判断「有没有新回复」。 */
    private var lastSeenId = 0L

    private var baselineSet = false

    /** 空会话里刚发出第一条：没有历史可当基线，回过来这条要读。 */
    fun startFresh() {
        lastSeenId = 0L
        baselineSet = true
    }

    /**
     * 喂一帧消息列表，返回这帧里**该朗读**的最新一条 assistant 正文；不需要读就返回 null。
     *
     * 读不读的判断放在这里，调用方只负责「拿到文本就播」。
     * 注意：开关关着时这里也会照常推进基线——关着期间到的回复不算新，重新打开也不会补读。
     */
    fun consume(messages: List<MessageEntity>): String? = consumeAll(messages).lastOrNull()

    /**
     * 喂一帧消息列表，返回这帧里**所有该朗读**的新 assistant 正文。
     *
     * 连发时一次回复会拆成多条消息，一帧里可能同时到好几条；只取最新那条会把前面的段落丢掉。
     * 调用方把这些正文拼起来播一次，才是「等消息全部发完再念」。
     * 沉默占位（`[[SILENCE]]…`）不是给用户听的话，直接跳过。
     */
    fun consumeAll(messages: List<MessageEntity>): List<String> {
        val newest = messages.filter { it.role == "assistant" }.maxOfOrNull { it.id } ?: 0L
        if (!baselineSet) {
            if (messages.isEmpty()) return emptyList()
            lastSeenId = newest
            baselineSet = true
            return emptyList()
        }
        if (newest <= lastSeenId) return emptyList()
        val fresh = messages.asSequence()
            .filter { it.role == "assistant" && it.id > lastSeenId && it.content.isNotBlank() }
            .filter { !it.content.startsWith(MoodDirective.SILENCE_MARKER) }
            .map { it.content }
            .toList()
        lastSeenId = newest
        return fresh
    }
}
