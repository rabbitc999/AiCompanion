package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.core.plugin.PluginAction
import com.rabbitc.aicompanion.core.plugin.PluginManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 发送前的插件拦截层。
 *
 * 两类拦截：
 * 1. `/command` 前缀 → `on_command`，由插件消费，命令本身**不落库、不发给模型**；
 * 2. 普通文本 → `on_before_send`，可改写文本或取消发送。
 *
 * 插件失败 / 没有插件接管时一律放行原文——扩展点绝不能挡住聊天主流程。
 */
object PluginSendGate {

    /**
     * @return 实际要发送的文本；null 表示这次发送被插件取消（命令已消费也算取消）。
     */
    suspend fun process(context: Context, text: String): String? {
        val manager = (context.applicationContext as? CompanionApp)?.pluginManager ?: return text
        if (text.startsWith("/") && text.length > 1) {
            val parts = text.drop(1).split(Regex("\\s+"), limit = 2)
            val command = parts[0]
            val args = parts.getOrNull(1).orEmpty()
            val argsJson = buildJsonObject { put("args", args) }.toString()
            val action = runCatching { manager.onCommand(command, argsJson) }.getOrNull()
            if (action != null) {
                applyAction(context, action)
                return null // 命令不进聊天，也不发给模型
            }
        }
        val ctxJson = buildJsonObject { put("text", text) }.toString()
        val action = runCatching { manager.onBeforeSend(ctxJson) }.getOrNull()
            ?: return text
        return when (action.name) {
            "cancel" -> null
            else -> action.stringField("text").ifBlank { text }
        }
    }

    /** 执行插件返回的副作用动作。未知动作只记 toast，不莽撞执行。 */
    private fun applyAction(context: Context, action: PluginAction) {
        val message = action.stringField("message")
        when (action.name) {
            "open_url" -> {
                val url = action.stringField("url")
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
            "launch_app" -> {
                val pkg = action.stringField("package")
                if (pkg.isNotBlank()) {
                    val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                    if (intent != null) {
                        runCatching {
                            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }
            }
            "notify", "inject_prompt", "send_message" -> Unit // 由各自宿主链路消费
            else -> Unit
        }
        if (message.isNotBlank()) {
            Toast.makeText(context, message.take(120), Toast.LENGTH_SHORT).show()
        }
    }
}
