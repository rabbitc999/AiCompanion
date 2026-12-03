package com.rabbitc.aicompanion.ui.group

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.rabbitc.aicompanion.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * **debug 专用**的调试指令接收器（release 里 [onReceive] 第一行就返回，什么都不做）。
 *
 * 用途：在没有鼠标的自动化环境里一条命令装好「验收群 + DeepSeek 服务」：
 * ```
 * adb shell am broadcast -a com.rabbitc.aicompanion.action.DEBUG_INSTALL \
 *     --es api_key sk-xxx --es topic "这周末怎么过"
 * ```
 * Key 只从 intent 里读，经 AndroidKeyStore 加密落库，**不写日志**。装完之后进「消息」页点那个群即可。
 */
class DebugCommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.action != ACTION_DEBUG_INSTALL) return
        val key = intent.getStringExtra(EXTRA_API_KEY).orEmpty().trim()
        val topic = intent.getStringExtra(EXTRA_TOPIC).orEmpty().trim()
            .ifBlank { DebugContentAcceptance.DEFAULT_TOPIC }
        val app = context.applicationContext
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val text = runCatching { DebugContentAcceptance.install(app, key, topic) }
                    .getOrElse { "失败：${it.message}" }
                // 只回显结果，不回显 Key
                android.util.Log.i("DebugCommand", text)
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        const val ACTION_DEBUG_INSTALL = "com.rabbitc.aicompanion.action.DEBUG_INSTALL"
        const val EXTRA_API_KEY = "api_key"
        const val EXTRA_TOPIC = "topic"
    }
}
