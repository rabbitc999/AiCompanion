package com.rabbitc.aicompanion.core.ai

/**
 * 发送失败后的「能不能自动重生成」判定与提示词。
 *
 * 网络抖动 / 服务端临时故障 / 限流这类失败，重试一次往往就好了，值得自动再打一次 API；
 * 但 Key 无效、余额不足、参数错误是确定性失败——重试只会再扣一次请求、拿到同样的错，
 * 用户取消更是必须立刻停。所以这里把两类严格分开，单聊和群聊共用同一套口径。
 *
 * 注意只做「判定 + 文案」的纯逻辑，不碰网络、不碰 Room，方便 JVM 单测穷举每种异常。
 */
object AiFailurePolicy {

    /** 可恢复失败最多额外重生成的次数（不含首次请求）。 */
    const val MAX_REGENERATE = 1

    /**
     * 这次失败值不值得自动重生成。
     *
     * 可恢复：网络 / 服务端 / 限流 / 解析 / 空输出（模型偶发吐空）。
     * 不可恢复：认证、余额、请求参数错误（含未知 4xx）、用户取消。
     * 其它兜底异常按「不可恢复」处理——来路不明的异常贸然重试，风险大于收益。
     */
    fun retryable(e: Throwable): Boolean = when (e) {
        is AiException.Network,
        is AiException.Server,
        is AiException.RateLimit,
        is AiException.Parse,
        is AiException.EmptyOutput,
        -> true
        else -> false
    }

    /**
     * 给用户看的失败原因：直接用异常自带的中文文案（[AiException] 已把状态码翻成可操作的提示）。
     * 非 [AiException] 的兜底异常取 message，仍取不到就用类名，绝不留空白气泡。
     */
    fun reason(e: Throwable): String {
        val raw = e.message?.trim().orEmpty()
        return raw.ifEmpty { e.javaClass.simpleName }
    }

    /**
     * 重生成时追加到请求尾部的增强提示词：只动尾部，不打穿稳定前缀缓存。
     * 明确告诉模型上一轮是「请求失败」而不是它说错话，别让它道歉或解释故障。
     */
    fun regenerateNote(reason: String): String =
        "上一轮请求失败（$reason），没有生成任何内容。请忽略这次失败，" +
            "直接给出你本来要说的那句话；不要道歉、不要解释故障、不要提到这次失败。"
}
