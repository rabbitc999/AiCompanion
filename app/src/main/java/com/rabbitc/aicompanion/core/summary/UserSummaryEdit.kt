package com.rabbitc.aicompanion.core.summary

import com.rabbitc.aicompanion.core.data.db.AppDatabase

/**
 * 用户亲手改写 / 删除摘要——也就是「改写记忆」和「失去记忆」。
 *
 * 和 [SingleChatSummarizer] 的自动滚动、AI 压缩 / 改写是两条独立路径：那边让模型重新归纳，
 * 这边只把用户写下的文字原样落库，不调模型、不读消息、不推进游标。
 *
 * **游标必须原样保留**：`summaryCursor` 记的是「已经摘要到第几条用户发言」。
 * 删除摘要时如果把游标清零，下一次滚动会把窗口外的旧对话重新摘要一遍，
 * 刚「忘掉」的事立刻又回来了，就不是失去记忆。改写的文本同理——它是用户写的当前记忆，
 * 不该让旧对话再进来盖掉它。群聊游标是「当前发言数」，保留它同样能避免立刻自动重生成。
 */
object UserSummaryEdit {

    /** 和 AI 摘要同一个上限（Token），避免用户写太长把动态区撑爆。 */
    const val LIMIT = SingleChatSummarizer.SUMMARY_LIMIT

    /** 一次落库的内容：文本 + 游标。游标始终沿用会话原值。 */
    data class Write(val text: String, val cursor: Int)

    /**
     * 用户改写：只去首尾空白、限长，不压平换行也不去列表符号——用户写下的结构就是他要的记忆。
     *
     * 摘要注入的是动态区，换行不会打穿稳定 system 的缓存前缀，留着没问题。
     */
    fun edit(raw: String, cursor: Int): Write = Write(TokenEstimator.truncate(raw.trim(), LIMIT), cursor)

    /** 删除：文本清空，游标原样带回（这是「真失忆」的关键，别顺手清零）。 */
    fun clear(cursor: Int): Write = Write("", cursor)

    /** 把用户改写的摘要写回单聊 / 群聊会话，游标不动。 */
    suspend fun save(db: AppDatabase, conversationId: Long, raw: String) {
        val conv = db.conversationDao().getById(conversationId) ?: return
        val write = edit(raw, conv.summaryCursor)
        db.conversationDao().setSummary(conversationId, write.text, write.cursor)
    }

    /** 清空摘要但保留游标，让被删掉的旧对话不会再被重新摘要回来。 */
    suspend fun clear(db: AppDatabase, conversationId: Long) {
        val conv = db.conversationDao().getById(conversationId) ?: return
        val write = clear(conv.summaryCursor)
        db.conversationDao().setSummary(conversationId, write.text, write.cursor)
    }
}
