package com.rabbitc.aicompanion.core.local

import com.rabbitc.aicompanion.core.ai.ChatMessage

/**
 * 把 DSH 组装好的消息列表拍成 Qwen3 的 ChatML 单串。
 *
 * 为什么不是「每条消息一次调用」：llama.cpp 的上下文靠 KV cache 累积，一次把完整
 * prompt 喂进去比分多次短调用快得多，也避免模板拼接错位。
 *
 * `/no_think`：Qwen3 默认会先在 ` thinking` 里推理再回答，角色扮演场景下那会把
 * 回复拉长、语气变报告体。用软开关关掉后像普通对话模型。
 */
object ChatMlPrompt {

    private const val IM_START = "<|im_start|>"
    private const val IM_END = "<|im_end|>"

    // 标签用拼接构造：直接写字面量曾经被工具链吃掉过 `<`，排查了很久。
    private val OPENER = "<" + "think" + ">"
    private val CLOSER = "<" + "/think" + ">"

    fun render(messages: List<ChatMessage>, noThink: Boolean = true): String {
        val sb = StringBuilder()
        var hasSystem = false

        for (m in messages) {
            val role = when (m.role) {
                "system" -> "system"
                "assistant" -> "assistant"
                else -> "user"
            }
            if (role == "system") hasSystem = true

            var content = m.content
            // 历史里若是带  thinking 的旧记录（早期没过滤时存下的），喂回去会教模型继续思考，
            // 这里统一洗一遍，只留台词。
            if (role == "assistant") content = stripThinking(content)
            // 本机模型不吃图片：历史里已经换成 [图片] 占位，当前轮再兜一次
            if (m.images.isNotEmpty()) {
                content = if (content.isBlank()) "[图片]" else "$content\n[图片]"
            }
            if (content.isBlank()) continue

            if (role == "system" && noThink && !content.contains("/no_think")) {
                content = "$content /no_think"
            }

            sb.append(IM_START).append(role).append('\n')
                .append(content).append(IM_END).append('\n')
        }

        // 没有 system 时也要关思考，否则首轮就会吐一大段推理
        if (!hasSystem && noThink) {
            sb.insert(0, "${IM_START}system\n/no_think$IM_END\n")
        }

        sb.append(IM_START).append("assistant").append('\n')
        // 关思考最有效的办法不是 /no_think（0.6B 根本不听），而是把「空的思考块」直接预填进去：
        // 模型接着往下写时思考段已经是闭合状态，只能直接说台词。
        // 实测同一条回复：230 token / 32 字 → 40 token / 32 字，20 秒变 2 秒。
        if (noThink) sb.append("$OPENER\n\n$CLOSER\n\n")
        return sb.toString()
    }

    /** 去掉模型可能残留的思考块，避免直接显示在气泡里。 */
    fun stripThinking(text: String): String {
        var out = text
        while (true) {
            val start = out.indexOf("<think>")
            if (start < 0) break
            val end = out.indexOf("</think>", start)
            out = if (end < 0) out.substring(0, start) else out.substring(0, start) + out.substring(end + CLOSER.length)
        }
        return out.trim()
    }
}

/**
 * 流式过滤思考块。
 *
 * `stripThinking` 只能处理「已经完整拿到全文」的场景；聊天是逐块上屏的，
 * 用户会在气泡里看到 ` thinking ... </think>` 的原始标记。所以这里在流式阶段就吞掉：
 * 开头若出现 ` thinking`，一直等到 `</think>` 之后才开始往外吐。
 *
 * 只处理开头的那一段——Qwen3 的思考块固定在最前面，回复中途再出现就当普通文本。
 */
internal class ThinkingStreamFilter {

    private val pending = StringBuilder()
    private var decided = false
    private var waitingEnd = false

    /** 返回这一块应该给 UI 的文本，可能为空。 */
    fun accept(piece: String): String {
        if (decided) return piece
        pending.append(piece)
        val text = pending.toString()

        val end = text.indexOf(CLOSER)
        if (text.trimStart().startsWith(OPENER)) {
            if (end < 0) {
                waitingEnd = true
                return ""
            }
            decided = true
            waitingEnd = false
            val rest = text.substring(end + CLOSER.length)
            pending.setLength(0)
            return rest.trimStart('\n')
        }
        // 可能正处在标签的开头几个字符，等齐了再判断
        val head = text.trimStart()
        if (head.length < OPENER.length && OPENER.startsWith(head)) return ""

        decided = true
        pending.setLength(0)
        return text
    }

    /** 生成结束时收尾：还在思考块里的内容一律不吐。 */
    fun flush(): String {
        if (decided) return ""
        decided = true
        val rest = pending.toString()
        pending.setLength(0)
        return if (waitingEnd) "" else rest
    }

    private companion object {
        const val OPENER = "<think>"
        const val CLOSER = "</think>"
    }
}
