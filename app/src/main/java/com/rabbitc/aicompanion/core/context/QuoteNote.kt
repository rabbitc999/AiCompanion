package com.rabbitc.aicompanion.core.context

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 引用消息在 prompt 里的纯文本形态。
 *
 * 用户在聊天里「引用」某条消息再发送时，界面上的引用块只是给人看的；这里负责让**模型**
 * 也知道他在接哪句话、那句话是什么时候说的。内容 / 发送者 / 时间 / 图片、文件占位都来自
 * 消息上的 quote 快照——原消息删了、或者已经掉出历史窗口，模型仍然能读懂这次引用。
 *
 * 格式故意用【引用消息】包住：模型对这类显式边界比对裸文字更敏感，不会把引用内容
 * 当成用户这一轮新说的话。
 */
object QuoteNote {

    private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** 没有引用内容时返回空串，调用方直接跳过（历史里绝大多数消息都没有引用）。 */
    fun render(
        sender: String,
        time: Long,
        content: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val body = content.trim()
        if (body.isEmpty()) return ""
        val stamp = if (time > 0) {
            FORMAT.withZone(zoneId).format(Instant.ofEpochMilli(time))
        } else {
            ""
        }
        val header = listOf(sender.trim(), stamp).filter { it.isNotEmpty() }.joinToString(" ")
        return if (header.isEmpty()) {
            "【引用消息】\n$body\n【引用结束】"
        } else {
            "【引用消息 $header】\n$body\n【引用结束】"
        }
    }
}
