package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.flow.Flow

/**
 * 统一请求入口：单聊 / 记忆 / 画像 / 主动消息都只认这个类。
 *
 * 只走 OpenAI 兼容的 HTTP 服务；本机推理通道随本机模型功能一起下线，
 * 原 `LOCAL_LLAMA` 服务在冷启动时由 `LegacyLocalModelCleanup` 清掉。
 */
class AiClient(
    private val remote: OpenAiCompatibleClient = OpenAiCompatibleClient(),
) {

    /** streamChat。 */
    fun streamChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        maxRetries: Int = 1,
        allowTools: Boolean = false,
        jsonOutput: Boolean = true,
        webSearch: Boolean = false,
    ): Flow<OpenAiCompatibleClient.StreamEvent> =
        remote.streamChat(config, messages, maxRetries, allowTools, jsonOutput, webSearch)

    /** completeChat。 */
    suspend fun completeChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        allowTools: Boolean = false,
        jsonOutput: Boolean = true,
        webSearch: Boolean = false,
    ): String =
        remote.completeChat(config, messages, allowTools, jsonOutput, webSearch)
}
