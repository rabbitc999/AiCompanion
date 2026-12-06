package com.rabbitc.aicompanion.core.export

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.relation.RelationDirective
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把一段会话导出成纯文本 / Markdown。
 *
 * 文档口径（§2.5）：**导出是渲染层的行为，不是内容层的行为**。所以模型从不产出文件，
 * 它只负责说话；「想留一份」由客户端把 `messages` 表渲染成 txt / md。这样模型不会开始
 * 幻想文件名，导出格式也能随时加。
 *
 * 关系哨兵（`<<REL:...>>`）必须剥掉：它是客户端协议，导出给人看的文本里不该出现。
 */
object ConversationExporter {

    data class Line(val time: Long, val speaker: String, val text: String)

    /**
     * @param messages 按时间正序的消息（含 system 提示行）
     * @param companionName 角色名，非 user 的消息都归到这个名字下
     * @param userName 导出文件里「我」显示成什么（默认「我」）
     */
    fun lines(
        messages: List<MessageEntity>,
        companionName: String,
        userName: String = "我",
    ): List<Line> = lines(messages) { m -> if (m.role == "user") userName else companionName }

    /**
     * 群聊版本：发言人由调用方逐条决定。
     *
     * 群里有 N 个人，一个 `companionName` 装不下，名字从消息自带的快照
     * `senderName` 取（踢人、改名都不回填历史，导出的就是当时的叫法）。
     */
    fun lines(messages: List<MessageEntity>, speakerOf: (MessageEntity) -> String): List<Line> =
        messages.mapNotNull { m ->
            val text = bodyOf(m)
            if (text.isEmpty() && m.attachmentIds.isBlank()) return@mapNotNull null
            Line(
                time = m.createdAt,
                speaker = speakerOf(m),
                text = if (text.isEmpty()) "[附件]" else text,
            )
        }

    /** 正文：AI 消息要剥掉关系哨兵，其余原样。 */
    private fun bodyOf(message: MessageEntity): String = when (message.role) {
        "assistant" -> RelationDirective.parseAndStrip(message.content).first
        else -> message.content
    }.trim()


    /** 纯文本：`[2026-12-06 15:30] 小雪：在呢`。 */
    fun toText(lines: List<Line>, title: String = ""): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        val sb = StringBuilder()
        if (title.isNotBlank()) sb.append(title).append("\n\n")
        lines.forEach { line ->
            sb.append("[").append(fmt.format(Date(line.time))).append("] ")
                .append(line.speaker).append("：").append(line.text).append("\n")
        }
        return sb.toString().trim()
    }

    /** Markdown：导出给别的工具看时更舒服（一行一条，粗体是发言人）。 */
    fun toMarkdown(lines: List<Line>, title: String = ""): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        val sb = StringBuilder()
        if (title.isNotBlank()) sb.append("# ").append(title).append("\n\n")
        lines.forEach { line ->
            sb.append("**").append(line.speaker).append("** · ")
                .append(fmt.format(Date(line.time))).append("\n\n")
                .append(line.text).append("\n\n")
        }
        return sb.toString().trim()
    }

    /**
     * 文件名：`小雪-20261206-1530.md`。
     *
     * 用角色名开头，用户导出几个人的会话后不用一个个点开看是谁。
     */
    fun fileName(companionName: String, at: Long = System.currentTimeMillis(), ext: String = "md"): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date(at))
        val safe = companionName.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").ifBlank { "会话" }
        return "$safe-$stamp.$ext"
    }
}
