package com.rabbitc.aicompanion.core.ai

/**
 * 统一请求入口：单聊 / 记忆 / 画像 / 主动消息都只认这个类。
 *
 * 只走 OpenAI 兼容的 HTTP 服务，统一非流式请求；本机推理通道随本机模型功能一起下线，
 * 原 `LOCAL_LLAMA` 服务在冷启动时由 `LegacyLocalModelCleanup` 清掉。
 */
class AiClient(
    private val remote: OpenAiCompatibleClient = OpenAiCompatibleClient(),
) {

    /** 非流式完整回复。 */
    suspend fun completeChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        allowTools: Boolean = false,
        jsonOutput: Boolean = true,
        webSearch: Boolean = false,
    ): String =
        remote.completeChat(config, messages, allowTools, jsonOutput, webSearch)
}
