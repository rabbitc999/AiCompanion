package com.rabbitc.aicompanion.core.voice

/**
 * 通话记录在聊天里是一张卡片消息。
 *
 * 用 role=system + 标记前缀落库：DshContext 的 completeTurns 只认 user/assistant，
 * 这张卡不会混进模型上下文；UI 侧看到前缀就渲染成带电话图标的气泡。
 * 颜色全部走主题 attr，不写死粉色。
 */
object CallCards {

    private const val PREFIX = "[[CALL:"
    private const val SUFFIX = "]]"

    fun encode(sessionId: Long, seconds: Int, turns: Int): String =
        "$PREFIX$sessionId$SUFFIX${duration(seconds)} · $turns 轮对话"

    fun parse(content: String): Long? {
        if (!content.startsWith(PREFIX)) return null
        val end = content.indexOf(SUFFIX, PREFIX.length)
        if (end < 0) return null
        return content.substring(PREFIX.length, end).toLongOrNull()
    }

    fun label(content: String): String {
        val end = content.indexOf(SUFFIX, PREFIX.length)
        return if (end < 0) content else content.substring(end + SUFFIX.length).trim()
    }

    fun duration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val m = s / 60
        return if (m == 0) "${s} 秒" else "$m 分 ${s % 60} 秒"
    }
}
