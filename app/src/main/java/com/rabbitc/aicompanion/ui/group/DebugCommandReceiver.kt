package com.rabbitc.aicompanion.ui.group

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * **debug 专用**的调试指令接收器（release 里 [onReceive] 第一行就返回，什么都不做）。
 *
 * 两条指令：
 * ```
 * # 1) 装「验收群 + DeepSeek 服务」
 * adb shell am broadcast -a com.rabbitc.aicompanion.action.DEBUG_INSTALL \
 *     --es api_key sk-xxx --es topic "这周末怎么过"
 *
 * # 2) 建一批角色（用于快速铺人设，--es people 传 JSON 数组）
 * adb shell am broadcast -a com.rabbitc.aicompanion.action.DEBUG_CREATE_COMPANIONS \
 *     --es people '[{"name":"沈砚","stage":"初识","styles":["高冷"],"doc":"…"}]'
 * ```
 * Key 只从 intent 里读，经 AndroidKeyStore 加密落库，**不写日志**。
 */
class DebugCommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val app = context.applicationContext
        val result = goAsync()

        when (intent.action) {
            ACTION_DEBUG_INSTALL -> {
                val key = intent.getStringExtra(EXTRA_API_KEY).orEmpty().trim()
                val topic = intent.getStringExtra(EXTRA_TOPIC).orEmpty().trim()
                    .ifBlank { DebugContentAcceptance.DEFAULT_TOPIC }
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

            ACTION_PLUGIN_PROBE -> {
                // 测试专用：跑一次 on_prompt，把插件返回的片段打到 logcat。
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val manager = (app as? com.rabbitc.aicompanion.CompanionApp)?.pluginManager
                        val ctx = org.json.JSONObject().put("text", text).put("role", "测试角色").toString()
                        val fragments = manager?.onPrompt(ctx).orEmpty()
                        android.util.Log.i(
                            "DebugCommand",
                            "plugin probe: " + fragments.joinToString(" | ") {
                                "id=${it.pluginId} skill=${it.injectSkill} frag=${it.fragment} skillLen=${it.skill.length}"
                            },
                        )
                    } finally {
                        result.finish()
                    }
                }
            }

            ACTION_OPEN_ACTIVITY -> {
                // 测试专用：从 adb 直接打开任意页面（含未导出的 Activity）。
                // debug 包才生效，release 首行已返回；类名必须属于本应用包名。
                val cls = intent.getStringExtra(EXTRA_CLASS).orEmpty()
                if (!cls.startsWith("com.rabbitc.aicompanion.")) {
                    android.util.Log.i("DebugCommand", "拒绝跳转外部类：$cls")
                    result.finish()
                    return
                }
                runCatching {
                    val target = Class.forName(cls)
                    val launch = Intent(context, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    android.util.Log.i("DebugCommand", "opened $cls")
                }.onFailure {
                    android.util.Log.i("DebugCommand", "open failed: ${it.message}")
                }
                result.finish()
            }

            ACTION_CREATE_COMPANIONS -> {
                // 两种输入都支持：
                //   --es people '<json>'           小载荷、无换行时方便
                //   --es people_file /sdcard/x.json  大载荷（角色长文本必然带换行和引号，
                //                                    走 shell 参数会被转义搞坏，所以推荐文件）
                var json = intent.getStringExtra(EXTRA_PEOPLE).orEmpty()
                val filePath = intent.getStringExtra(EXTRA_PEOPLE_FILE).orEmpty()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        if (json.isBlank() && filePath.isNotBlank()) {
                            json = runCatching {
                                java.io.File(filePath).readText(Charsets.UTF_8)
                            }.getOrElse { "" }
                            if (json.isBlank()) {
                                android.util.Log.i("DebugCommand", "读不到 $filePath")
                                return@launch
                            }
                        }
                        val text = runCatching { createCompanions(app, json) }
                            .getOrElse { "创建失败：${it.message}" }
                        android.util.Log.i("DebugCommand", text)
                    } finally {
                        result.finish()
                    }
                }
            }

            else -> result.finish()
        }
    }

    /**
     * 按 JSON 批量建角色。字段全部可选（除了 name）：
     * `name` / `stage` / `styles` / `dynamics` / `emotions` / `expressions` / `sliders` / `doc`。
     *
     * 走 DAO 而不是直接改库文件——release 包 `run-as` 读不到库，debug 包自己写才可靠，
     * 也保证 schema、索引、WAL 都是 Room 管的那一套。
     */
    private suspend fun createCompanions(context: Context, json: String): String {
        if (json.isBlank()) return "people 为空"
        val arr = org.json.JSONArray(json)
        val db = AppDatabase.get(context)
        val existing = db.companionDao().getAll().map { it.name }.toMutableSet()
        var created = 0
        val names = mutableListOf<String>()

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) continue
            val rawName = o.optString("name").trim()
            if (rawName.isEmpty()) continue
            // 重名加后缀，避免和已有角色混淆
            var name = rawName
            if (name in existing) {
                var n = 2
                while ("$rawName$n" in existing) n++
                name = "$rawName$n"
            }
            existing += name

            // longDoc 属于 Personality 的一部分（PromptAssembler.Personality.longDoc），
            // 不是 companions 表的列——所以统一塞进 personalityJson。
            val p = org.json.JSONObject()
            for (key in listOf("styles", "dynamics", "emotions", "expressions")) {
                o.optJSONArray(key)?.let { p.put(key, it) }
            }
            o.optJSONObject("sliders")?.let { p.put("sliders", it) }
            o.optString("doc").takeIf { it.isNotBlank() }?.let { p.put("longDoc", it) }

            db.companionDao().upsert(
                CompanionEntity(
                    name = name,
                    personalityJson = p.toString(),
                    relationshipStage = o.optString("stage").ifBlank { "初识" },
                    boundProviderId = 0,
                ),
            )
            names += name
            created++
        }
        return "已创建 $created 个角色：" + names.joinToString("、")
    }

    companion object {
        const val ACTION_DEBUG_INSTALL = "com.rabbitc.aicompanion.action.DEBUG_INSTALL"
        const val ACTION_CREATE_COMPANIONS =
            "com.rabbitc.aicompanion.action.DEBUG_CREATE_COMPANIONS"
        const val ACTION_OPEN_ACTIVITY = "com.rabbitc.aicompanion.action.DEBUG_OPEN_ACTIVITY"
        const val EXTRA_CLASS = "class"
        const val ACTION_PLUGIN_PROBE = "com.rabbitc.aicompanion.action.DEBUG_PLUGIN_PROBE"
        const val EXTRA_TEXT = "text"
        const val EXTRA_API_KEY = "api_key"
        const val EXTRA_TOPIC = "topic"
        const val EXTRA_PEOPLE = "people"
        const val EXTRA_PEOPLE_FILE = "people_file"
    }
}
