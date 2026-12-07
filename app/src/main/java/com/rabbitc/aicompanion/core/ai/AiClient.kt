package com.rabbitc.aicompanion.core.ai

import com.rabbitc.aicompanion.core.local.LocalLlamaClient
import kotlinx.coroutines.flow.Flow

/**
 * 统一入口：按 [AiEndpointConfig.protocol] 把一次请求分给远端 HTTP 或本机引擎。
 *
 * 上层（单聊 / 群聊 / 记忆 / 画像 / 主动消息）只认这个类，不再直接 new 具体客户端——
 * 这样「本机模型」就是一条普通的服务配置，而不是第二条代码路径。
 */
class AiClient(
    private val lane: Lane = Lane.CHAT,
    private val remote: OpenAiCompatibleClient = OpenAiCompatibleClient(),
    private val local: LocalLlamaClient = LocalLlamaClient(lane.nativeId),
) {

    /**
     * 本机模型的两条通道。
     *
     * 本机推理有个远端没有的约束：**前缀复用**。聊天每轮都重发 system + 完整历史，
     * 如果和「记忆抽取」这类后台任务共用一条 KV，后台一跑就把聊天攒下的前缀冲掉了，
     * 下一轮聊天又得从零 prefill（实测前缀复用率从 ~99% 掉到 0.4%，等于白做）。
     * 所以聊天走主通道，后台任务走辅助通道，各自保留自己的 KV 前缀。
     */
    enum class Lane(val nativeId: Int) {
        CHAT(0),
        AUX(1),
    }

    fun streamChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        maxRetries: Int = 1,
        /** 只有主聊天请求才带 server tools；本机模型忽略。 */
        allowTools: Boolean = false,
        jsonOutput: Boolean = true,
        webSearch: Boolean = false,
    ): Flow<OpenAiCompatibleClient.StreamEvent> =
        if (config.isLocal) {
            local.streamChat(config, messages)
        } else {
            remote.streamChat(config, messages, maxRetries, allowTools, jsonOutput, webSearch)
        }

    suspend fun completeChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
        allowTools: Boolean = false,
        jsonOutput: Boolean = true,
        webSearch: Boolean = false,
    ): String =
        if (config.isLocal) {
            local.completeChat(config, messages)
        } else {
            remote.completeChat(config, messages, allowTools, jsonOutput, webSearch)
        }
}
