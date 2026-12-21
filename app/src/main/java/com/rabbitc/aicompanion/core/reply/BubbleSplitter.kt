package com.rabbitc.aicompanion.core.reply

/**
 * 连发拆分：正文里的空行 = 一条新气泡。
 *
 * 实时回复（[ChatReply.bubbles]）和历史迁移都走这里，保证「空行即连发」的口径一致。
 * 两个容易踩的坑：
 * - 代码块（```svg / ```html）里的空行是源码的一部分，拆开会破坏图；
 * - 一次回复刷屏式空行不能变成几十条消息，超出上限就并回最后一条。
 */
object BubbleSplitter {

    /** 一次回复最多几条气泡。 */
    const val MAX_BUBBLES = 6

    /**
     * 按空行拆分正文。无空行时返回单元素列表；空正文返回空列表。
     * 每段都 trim 过，段内不再带空行（溢出的段用单换行并进最后一条）。
     */
    fun split(text: String, max: Int = MAX_BUBBLES): List<String> {
        val body = text.trim()
        if (body.isEmpty()) return emptyList()

        val out = ArrayList<String>()
        val current = StringBuilder()
        var inFence = false

        /** 刷新。 */
        fun flush() {
            val part = current.toString().trim()
            if (part.isNotEmpty()) out += part
            current.setLength(0)
        }

        body.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                // 围栏行本身要保留，且围栏内的空行不算分段
                inFence = !inFence
                if (current.isNotEmpty()) current.append('\n')
                current.append(line)
                return@forEach
            }
            if (!inFence && trimmed.isEmpty()) {
                flush()
                return@forEach
            }
            if (current.isNotEmpty()) current.append('\n')
            current.append(line)
        }
        flush()

        if (out.isEmpty()) return listOf(body)
        if (out.size <= max) return out
        // 溢出段并回最后一条，用单换行，避免这个气泡里又出现空行
        return out.take(max - 1) + listOf(out.drop(max - 1).joinToString("\n"))
    }
}
