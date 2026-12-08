package com.rabbitc.aicompanion.core.plugin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 插件声明式 UI 的节点树。
 *
 * 只支持 card / row / button / label 四类，避免插件定义任意 View 导致 inflation 攻击。
 * 解析失败一律返回 null（宿主跳过这段 UI），不让插件的声明影响主页面。
 */
data class PluginUiNode(
    val type: String,
    val text: String = "",
    /** button 的 actionId，点击时回传 `on_ui_action(id, payload)`。 */
    val id: String = "",
    val payload: String = "",
    val children: List<PluginUiNode> = emptyList(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val ALLOWED = setOf("card", "row", "button", "label")
        const val MAX_NODES = 40
        const val MAX_TEXT = 200

        fun parse(raw: String): PluginUiNode? {
            val obj = runCatching { json.parseToJsonElement(raw.trim()).jsonObject }.getOrNull()
                ?: return null
            var count = 0
            fun build(o: JsonObject): PluginUiNode? {
                if (++count > MAX_NODES) return null
                val type = o["type"]?.jsonPrimitive?.contentOrNull ?: return null
                if (type !in ALLOWED) return null
                val array = o["children"] as? JsonArray
                val children = array?.mapNotNull { it as? JsonObject }?.mapNotNull { build(it) }.orEmpty()
                return PluginUiNode(
                    type = type,
                    text = o["text"]?.jsonPrimitive?.contentOrNull.orEmpty().take(MAX_TEXT),
                    id = o["id"]?.jsonPrimitive?.contentOrNull.orEmpty().take(80),
                    payload = o["payload"]?.jsonPrimitive?.contentOrNull.orEmpty().take(500),
                    children = children,
                )
            }
            return build(obj)
        }
    }

    /** 供纯 JVM 单测：把节点树序列化回规范 JSON（递归）。 */
    fun toJson(): String = buildString {
        append("{\"type\":\"").append(type).append("\"")
        if (text.isNotBlank()) append(",\"text\":\"").append(text.replace("\"", "\\\"")).append("\"")
        if (id.isNotBlank()) append(",\"id\":\"").append(id.replace("\"", "\\\"")).append("\"")
        if (payload.isNotBlank()) append(",\"payload\":\"").append(payload.replace("\"", "\\\"")).append("\"")
        if (children.isNotEmpty()) {
            append(",\"children\":[")
            children.forEachIndexed { i, c -> if (i > 0) append(','); append(c.toJson()) }
            append(']')
        }
        append('}')
    }
}
