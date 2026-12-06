package com.rabbitc.aicompanion.core.local

import android.util.Log
import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 本机模型客户端：对上层提供和 [OpenAiCompatibleClient] **完全一样**的流式接口。
 *
 * 这样单聊、群聊、记忆抽取、画像分析都不用改调用方式——只是端点从 HTTP 换成了 JNI。
 * 差异只有两处：没有 Key、不支持图片（降级成 [图片] 占位）。
 */
class LocalLlamaClient(
    /** 通道：0 = 聊天主通道，1 = 后台任务（记忆/画像/总结）。决定用哪条 KV 前缀。 */
    private val lane: Int = 0,
) {

    private val TAG = "LocalLlamaClient"

    fun streamChat(
        config: AiEndpointConfig,
        messages: List<ChatMessage>,
    ): Flow<OpenAiCompatibleClient.StreamEvent> = channelFlow {
        val file = LocalModels.require(config.model)
        val contextSize = resolveContext(config)
        // DSH 的预算是按云端模型定的（20 轮 / 24k 字符），本机 4k 窗口装不下，
        // 这里按字符数再从尾部截一刀：system 必留，从最旧的一轮开始丢。
        // 只有聊天通道关思考：后台任务（记忆抽取 / 画像）要的是结构化 JSON，
        // 预填空思考块会让它直接收尾成空输出，反而坏事。
        val prompt = ChatMlPrompt.render(trimToBudget(messages, contextSize), noThink = lane == 0)

        // 加载模型要几百毫秒到几秒（首次还要读 400MB+），不能占着主线程
        val handle = withContext(Dispatchers.IO) {
            runCatching { LocalLlamaEngine.acquire(file.absolutePath, contextSize) }
                .getOrElse { throw AiException.BadRequest(it.message ?: "本机模型加载失败") }
        }

        // 取消令牌：只叫停这一次生成，不会连带停掉并发跑着的记忆抽取
        val token = LocalLlamaEngine.newCancelToken()

        val generation = launch(Dispatchers.IO) {
            val raw = StringBuilder()
            val filter = ThinkingStreamFilter()
            try {
                val startedAt = System.currentTimeMillis()
                val n = LlamaBridge.nativeGenerate(
                    handle = handle,
                    prompt = prompt,
                    maxTokens = config.maxOutputTokens.coerceAtLeast(16),
                    temperature = config.temperature.toFloat().coerceIn(0f, 1.2f),
                    topP = TOP_P,
                    topK = TOP_K,
                    repeatPenalty = REPEAT_PENALTY,
                    cancelToken = token,
                    lane = lane,
                ) { piece ->
                    raw.append(piece)
                    val visible = filter.accept(piece)
                    if (visible.isNotEmpty()) {
                        channel.trySend(OpenAiCompatibleClient.StreamEvent.Delta(visible))
                    }
                }
                val tail = filter.flush()
                if (tail.isNotEmpty()) {
                    channel.trySend(OpenAiCompatibleClient.StreamEvent.Delta(tail))
                }
                if (n < 0 && raw.isEmpty()) {
                    throw AiException.BadRequest(describe(n, contextSize))
                }
                val text = ChatMlPrompt.stripThinking(raw.toString())
                val elapsed = System.currentTimeMillis() - startedAt
                Log.i(TAG, "本机生成完成 tokens=$n chars=${text.length} 耗时=${elapsed}ms ctx=$contextSize")
                channel.send(OpenAiCompatibleClient.StreamEvent.Completed(text, null))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                channel.close(if (e is AiException) e else AiException.BadRequest(e.message ?: "本机模型生成失败"))
                return@launch
            } finally {
                // 令牌是 native 分配的裸指针，必须等 nativeGenerate 真的返回后再释放，
                // 否则生成线程会读已释放的内存。
                LocalLlamaEngine.freeCancelToken(token)
            }
            channel.close()
        }

        awaitClose {
            generation.cancel()
            // native 里的循环靠这个标志退出；否则协程结束了线程还在烧 CPU
            LocalLlamaEngine.cancel(token)
        }
    }

    suspend fun completeChat(config: AiEndpointConfig, messages: List<ChatMessage>): String =
        streamChat(config.copy(streaming = false), messages)
            .filterIsInstance<OpenAiCompatibleClient.StreamEvent.Completed>()
            .last()
            .fullText

    /**
     * 本机上下文长度：取「配置值」和「这个模型的建议值」里小的那个。
     *
     * KV cache 按 token 线性吃内存（0.6B 约 112KB/token），4096 就是 450MB 起步，
     * 中低端机直接 OOM 甚至把系统拖崩。所以宁可上下文短一点，也不能把机器撑爆。
     */
    private fun resolveContext(config: AiEndpointConfig): Int {
        val recommended = ModelCatalog.all.firstOrNull { it.fileName == config.model }?.recommendedContext
        val asked = config.contextSize.coerceIn(MIN_CONTEXT, MAX_CONTEXT)
        return recommended?.let { minOf(asked, it) } ?: asked
    }

    private fun describe(code: Int, contextSize: Int): String = when (code) {
        -5 -> "上下文太长了：这个本机模型只有 $contextSize tokens，去设置里把上下文调小或缩短角色设定"
        -6 -> "推理失败：机型内存可能不够，试试更小的模型"
        -4 -> "提示词编码失败（可能是设定里有异常字符）"
        else -> "本机模型生成失败（错误码 $code）"
    }

    /**
     * 按字符预算截断消息。
     *
     * 中文在 Qwen 的分词里大约 1 字 ≈ 1 token，所以直接拿字符数当 token 数估，
     * 留 15% 给回复和模板标记。system 永远保留（人设没了角色就散了），
     * 其余从最旧的开始丢，且保证 user/assistant 成对丢弃。
     */
    private fun trimToBudget(messages: List<ChatMessage>, contextSize: Int): List<ChatMessage> {
        val budget = (contextSize * 0.85).toInt()
        val system = messages.filter { it.role == "system" }
        val rest = messages.filter { it.role != "system" }
        var used = system.sumOf { it.content.length + 16 }
        val kept = ArrayDeque<ChatMessage>()
        for (m in rest.asReversed()) {
            val cost = m.content.length + 16
            if (used + cost > budget) break
            used += cost
            kept.addFirst(m)
        }
        // 首条必须是 user：丢掉孤儿 assistant，避免模板里出现「assistant 接 assistant」
        while (kept.isNotEmpty() && kept.first().role != "user") kept.removeFirst()
        if (kept.isEmpty()) {
            // 实在装不下：只留最后一条 user 的前半截
            val last = rest.lastOrNull() ?: return system
            return system + last.copy(content = last.content.take(budget / 2))
        }
        return system + kept
    }

    private companion object {
        /** 0.6B 用 2048 就够；1.7B 给 4096 才放得下 DSH 的上下文预算。 */
        const val MIN_CONTEXT = 1024
        const val MAX_CONTEXT = 8192
        const val TOP_P = 0.9f
        const val TOP_K = 40
        const val REPEAT_PENALTY = 1.1f
    }
}
