package com.rabbitc.aicompanion.core.ai

/** AI 网络层错误分类。 */
sealed class AiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 网络不可达 / DNS / 超时，可重试。 */
    class Network(message: String, cause: Throwable? = null) : AiException(message, cause)

    /** 401/403：Key 无效或无权限，不应重试。 */
    class Auth(message: String) : AiException(message)

    /** 429：限流，可退避重试。 */
    class RateLimit(message: String) : AiException(message)

    /** 400/404 等请求错误（模型不存在、参数错误）。 */
    class BadRequest(message: String) : AiException(message)

    /** 5xx 服务端错误，可重试。 */
    class Server(message: String) : AiException(message)

    /** 响应解析失败。 */
    class Parse(message: String, cause: Throwable? = null) : AiException(message, cause)

    /** 用户取消。 */
    object Cancelled : AiException("已取消")
}

fun classifyHttpError(code: Int, body: String): AiException = when (code) {
    401, 403 -> AiException.Auth("认证失败($code)：请检查 API Key 与 Base URL")
    429 -> AiException.RateLimit("请求过于频繁(429)：${body.take(200)}")
    in 400..499 -> AiException.BadRequest("请求错误($code)：${body.take(200)}")
    in 500..599 -> AiException.Server("服务商错误($code)：${body.take(200)}")
    else -> AiException.Server("未知错误($code)：${body.take(200)}")
}
