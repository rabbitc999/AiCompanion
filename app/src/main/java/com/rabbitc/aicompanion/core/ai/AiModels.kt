package com.rabbitc.aicompanion.core.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 一条对话消息。
 *
 * [images] 为 base64 data-url 列表（仅 vision 请求使用）。
 * 序列化到 OpenAI Compatible 请求时：无图片为字符串 content，有图片为分段 content。
 */
data class ChatMessage(
    val role: String,
    val content: String,
    val images: List<String> = emptyList(),
) {
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("role", role)
        if (images.isEmpty()) {
            put("content", content)
        } else {
            put(
                "content",
                JsonArray(
                    listOf(
                        buildJsonObject {
                            put("type", "text")
                            put("text", content)
                        },
                    ) + images.map { dataUrl ->
                        buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject { put("url", dataUrl) })
                        }
                    },
                ),
            )
        }
    }
}

@Serializable
data class ChatCompletionChoice(
    val index: Int = 0,
    val message: ChoiceMessage? = null,
    val delta: ChoiceMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
data class ChoiceMessage(
    val role: String = "",
    val content: String = "",
    /** 思考模式（DeepSeek V4 等）思维链内容，与 content 同级。 */
    @SerialName("reasoning_content") val reasoningContent: String? = null,
)

@Serializable
data class ChatCompletionResponse(
    val id: String = "",
    val choices: List<ChatCompletionChoice> = emptyList(),
    val error: OpenAiError? = null,
)

@Serializable
data class OpenAiError(
    val message: String = "",
    val type: String = "",
    val code: String = "",
)
