package com.rabbitc.aicompanion.core.ai

/** AI 网络层错误分类。 */
sealed class AiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 网络不可达 / DNS / 超时，可重试。 */
    class Network(message: String, cause: Throwable? = null) : AiException(message, cause)

    /** 401/403：Key 无效或无权限，不应重试。 */
    class Auth(message: String) : AiException(message)

    /** 402：余额不足，不可重试。 */
    class Balance(message: String) : AiException(message)

    /** 429：限流，可退避重试。 */
    class RateLimit(message: String) : AiException(message)

    /** 400/404 等请求错误（模型不存在、参数错误）。 */
    class BadRequest(message: String) : AiException(message)

    /** 5xx 服务端错误，可重试。 */
    class Server(message: String) : AiException(message)

    /** 响应解析失败。 */
    class Parse(message: String, cause: Throwable? = null) : AiException(message, cause)

    /** 模型最终只输出空对象（如 `{}`）：没有可上屏的正文，不落气泡，只在错误条说明。 */
    object EmptyOutput : AiException("AI输出信息失败")

    /** 用户取消。 */
    object Cancelled : AiException("已取消")
}

/**
 * HTTP 错误 → 用户能照着做的中文提示。
 *
 * 所有 AI 请求（单聊 / 群聊 / 记忆 / 画像 / 文件解析 / 转发摘要）都走这一个入口，
 * 所以 DeepSeek 文档里的错误码只需要在这里维护一份。
 */
fun classifyHttpError(code: Int, body: String): AiException {
    val detail = errorDetail(body)
    return when (code) {
        400 -> AiException.BadRequest("请求格式错误（400）：请检查模型与参数配置$detail")
        401 -> AiException.Auth("认证失败（401）：API Key 错误或无效，请检查「AI 服务」配置$detail")
        402 -> AiException.Balance("余额不足（402）：请确认账户余额并充值$detail")
        403 -> AiException.Auth("认证失败（403）：没有权限或 Key 无效$detail")
        408 -> AiException.Network("请求超时（408）：请检查网络后重试$detail")
        413 -> AiException.BadRequest("文件过大（413）：请减小文件后重试$detail")
        422 -> AiException.BadRequest("参数错误（422）：请检查模型与参数配置$detail")
        429 -> AiException.RateLimit("请求速率达到上限（429）：请稍后重试$detail")
        500 -> AiException.Server("服务器故障（500）：请稍后重试$detail")
        503 -> AiException.Server("服务器繁忙（503）：请稍后重试$detail")
        504 -> AiException.Server("网关超时（504）：请稍后重试或减小文件$detail")
        in 400..499 -> AiException.BadRequest("请求错误（$code）：请检查请求参数$detail")
        in 500..599 -> AiException.Server("服务商错误（$code）：请稍后重试$detail")
        else -> AiException.Server("未知错误（$code）：请稍后重试$detail")
    }
}

/** 从错误体里抠 `message`，抠不到就带原文；最多 200 字，别把整页 HTML 塞进气泡。 */
private fun errorDetail(body: String): String {
    val text = body.trim()
    if (text.isEmpty()) return ""
    val message = Regex("\"message\"\\s*:\\s*\"([^\"]{0,200})\"").find(text)?.groupValues?.get(1)
    return "（${(message ?: text).take(200)}）"
}
