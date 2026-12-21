package com.rabbitc.aicompanion.core.plugin

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.rabbitc.aicompanion.CompanionApp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 插件定时器到点后调 `on_timer(id)`；notify 动作交给宿主的消息通道。 */
class PluginTimerWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    /**
     * 执行后台任务。
     * @return Result
     */
    override suspend fun doWork(): Result {
        val pluginId = inputData.getString(KEY_PLUGIN_ID) ?: return Result.success()
        val timerId = inputData.getString(KEY_TIMER_ID) ?: return Result.success()
        val manager = (applicationContext as? CompanionApp)?.pluginManager ?: return Result.success()
        val ctx = buildJsonObject {
            put("timer_id", timerId)
            put("fired_at", System.currentTimeMillis())
        }.toString()
        val action = runCatching { manager.onTimer(timerId) }.getOrNull() ?: return Result.success()
        if (action.name == "notify") {
            val message = action.stringField("message")
            if (message.isNotBlank()) {
                android.util.Log.i("PluginTimer", "[$pluginId] notify: ${message.take(120)}")
            }
        }
        return Result.success()
    }

    companion object {
        const val KEY_PLUGIN_ID = "plugin_id"
        const val KEY_TIMER_ID = "timer_id"
    }
}
