package com.rabbitc.aicompanion.core.forward

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 转发聊天记录的一条消息快照。
 *
 * 只存**能显示的信息**：正文、时间、谁说的，以及「这里原本有图片 / 文件」的占位。
 * 不存附件路径——用户明确要求转发记录不携带图片/文件本体，原消息删了也不影响这份快照。
 */
@Serializable
data class ForwardItem(
    /** 发送者显示名（昵称快照）。 */
    val sender: String,
    /** 是否「我」说的：详情页靠它决定气泡左右。 */
    val mine: Boolean,
    /** 原消息时间。 */
    val at: Long,
    /** 正文（已剥掉关系 / 情绪哨兵）。 */
    val text: String = "",
    /** 原消息带图片：只留占位，详情页显示「[图片]」，不复制图片本体。 */
    val hasImage: Boolean = false,
    /** 原消息带文件：只留占位，详情页显示「[文件]」，不复制文件本体。 */
    val hasFile: Boolean = false,
    /** 原消息本身也是一条转发记录：只留占位「[记录]」，不复制那份快照。 */
    val hasRecord: Boolean = false,
    /**
     * 发送者头像引用（自定义头像的 `file:` 路径）；空串表示用预设头像。
     * 仅用于详情页展示真实头像，旧快照没有此字段时按默认值空串处理，兼容历史数据。
     */
    val avatarRef: String = "",
) {
    /** 卡片预览里的一行，例如「小圆：加了」。 */
    fun previewLine(): String {
        val body = buildString {
            if (text.isNotBlank()) append(text)
            if (hasImage) {
                if (isNotBlank()) append(" ")
                append("[图片]")
            }
            if (hasFile) {
                if (isNotBlank()) append(" ")
                append("[文件]")
            }
            if (hasRecord) {
                if (isNotBlank()) append(" ")
                append("[记录]")
            }
        }
        return "$sender：$body"
    }

    /** 详情页气泡正文：文字 + 附件占位；只有附件时也能成一条气泡。 */
    fun displayText(): String = previewLine().substringAfter("：")
}

/**
 * 一次转发的完整快照。
 *
 * **内联存在消息的 `content` 里**（前缀 + JSON），不另建表：
 * - 转发记录跟着消息一起落库 / 一起被删，删消息就等于删快照，不会出现孤儿记录；
 * - 不需要数据库迁移，老库直接可用；
 * - `role=forward` 让 [com.rabbitc.aicompanion.core.context.DshContext] 的轮次组装天然跳过它，
 *   一大段 JSON 不会进模型上下文（否则既烧 token 又会污染角色人格）。
 */
@Serializable
data class ForwardSnapshot(
    /** 「与XXX的聊天记录」。 */
    val title: String,
    val items: List<ForwardItem>,
) {
    /** 卡片里前几行的摘要：标题下面最多 4 行，多了由详情页看全文。 */
    fun previewLines(limit: Int = 4): List<String> =
        items.take(limit).map { it.previewLine().take(60) }

    /**
     * 转给模型看的可读文本。
     *
     * 气泡里那串 [[FORWARD]]JSON 绝不能直接进 prompt（既烧 token 又污染人格），
     * 但用户转来一段聊天记录就是想让 AI 读里面的内容。这里把快照还原成
     * 「谁 · 时间：正文」的纯文本，图片/文件/嵌套记录用占位——快照本身就没存本体。
     *
     * [limit] 限制条数、[maxChars] 限制总长，避免一份长记录把上下文撑爆；
     * 超出时明确告诉模型「后面省略了」，而不是让它以为记录就这么多。
     */
    fun promptText(limit: Int = 30, maxChars: Int = 4000): String {
        val kept = items.take(limit)
        val lines = kept.map { item ->
            val stamp = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(item.at))
            "${item.sender} $stamp：${item.displayText()}"
        }
        val body = lines.joinToString("\n")
        val omitted = items.size > kept.size
        val tail = if (omitted) "\n（后面还有 ${items.size - kept.size} 条，这里省略了）" else ""
        val full = "【聊天记录：${title}】\n$body$tail【聊天记录结束】"
        return if (full.length <= maxChars) full else full.take(maxChars).trimEnd() + "\n（记录过长，已截断）【聊天记录结束】"
    }

    companion object {
        /** 转发消息用独立 role：存的是内联快照 JSON，进 prompt 前必须先转成可读文本。 */
        const val ROLE = "forward"

        private const val PREFIX = "[[FORWARD]]"
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * 是否为转发。
         * @param content 正文
         */
        fun isForward(content: String): Boolean = content.startsWith(PREFIX)

        /**
         * 编码。
         * @param snapshot 输入参数 snapshot
         */
        fun encode(snapshot: ForwardSnapshot): String =
            PREFIX + json.encodeToString(ForwardSnapshot.serializer(), snapshot)

        /** 解析失败返回 null：老消息 / 脏数据宁可不显示卡片，也不能把裸 JSON 摊在气泡里。 */
        fun decode(content: String): ForwardSnapshot? {
            if (!isForward(content)) return null
            return runCatching {
                json.decodeFromString(ForwardSnapshot.serializer(), content.removePrefix(PREFIX))
            }.getOrNull()
        }

        /** 标题只写对方名字，不写「我和XXX」——两个名字并排太冗余。 */
        fun singleTitle(otherName: String): String = "与${otherName}的聊天记录"
    }
}
