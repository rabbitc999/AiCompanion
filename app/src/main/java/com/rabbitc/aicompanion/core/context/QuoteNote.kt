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

    /**
     * 收藏气泡上的短标签。它会原样进 prompt，但「引用收藏」四个字会让模型误以为
     * 「用户分享了一个我打不开的收藏」，于是答「我看不见，你截图给我」——真机上复现过。
     * prompt 里把它展开成明确指令：紧随其后的正文就是收藏内容，直接读、直接回应。
     * 气泡显示不受影响（adapter 用的是原始 quoteContent）。
     */
    private const val FAVORITE_MARK = "引用收藏"
    private const val FAVORITE_HINT =
        "引用收藏：下面紧跟着的正文就是这条收藏的具体内容，请直接阅读并回应，不要说看不到收藏"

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
        val shown = if (body == FAVORITE_MARK) FAVORITE_HINT else body
        return if (header.isEmpty()) {
            "【引用消息】\n$shown\n【引用结束】"
        } else {
            "【引用消息 $header】\n$shown\n【引用结束】"
        }
    }
}
