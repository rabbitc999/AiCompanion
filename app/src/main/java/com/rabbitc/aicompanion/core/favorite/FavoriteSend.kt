package com.rabbitc.aicompanion.core.favorite

import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.core.data.db.QuoteSnapshot

/**
 * 「发送收藏消息」时的文案处理。
 *
 * 收藏存的是**快照**：正文、发送者名字、原消息时间都在快照里，原消息删了也还在。
 * 发到聊天里时和「引用消息」用同一套视觉：气泡里先是一个引用块（浅色小字抬头 + 块内文案），
 * 下面才是收藏正文。所以这里产出两样东西：
 *
 * 1. **正文** [body]：收藏快照里的 `content` 已经是「剥掉关系 / 情绪哨兵后的可读文本」，
 *    但可能很长、可能带首尾空白。统一裁到 [MAX_LENGTH]，避免一条收藏把 prompt 撑爆。
 * 2. **引用快照** [quote]：抬头写来源与时间，块内写「引用收藏」。与原消息引用唯一的区别是
 *    `messageId = 0`——收藏是独立快照，不跳原消息（原消息可能已被删除）。
 *
 * 抽成纯函数是为了能单测（正文裁剪、快照拼装）。
 */
object FavoriteSend {

    /** 单条收藏正文的最大字数：够放一整段话，又不至于把上下文撑爆。 */
    const val MAX_LENGTH = 2000

    /**
     * 送进聊天的正文。
     *
     * 空白收藏返回空串（调用方据此放弃发送）；超长时截断并补一个省略号，
     * 让用户知道内容被裁过。
     */
    fun body(content: String, maxLength: Int = MAX_LENGTH): String {
        val text = content.trim()
        if (text.isEmpty()) return ""
        if (text.length <= maxLength) return text
        return text.take(maxLength).trimEnd() + "…"
    }

    /**
     * 引用块快照：让收藏气泡和「引用消息」长得一模一样——抬头是原发送者 + 时间，
     * 块内写「引用收藏」标明来源（普通引用块内写的是被引用消息正文）。
     *
     * `messageId = 0`：收藏是独立快照，点引用块不会跳到原消息（原消息可能已删）。
     */
    /** 气泡上显示的短文案：和引用块风格一致，浅色小字一行。 */
    const val QUOTE_TEXT = "引用收藏"

    /**
     * 引用。
     * @param favorite 是否收藏
     */
    fun quote(favorite: FavoriteEntity): QuoteSnapshot = QuoteSnapshot(
        messageId = 0L,
        sender = favorite.senderName.trim().ifEmpty { "收藏" },
        time = favorite.savedAt,
        content = QUOTE_TEXT,
    )

}
