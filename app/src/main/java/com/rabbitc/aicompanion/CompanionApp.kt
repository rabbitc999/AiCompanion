package com.rabbitc.aicompanion

import android.app.Application
import com.rabbitc.aicompanion.core.data.ConversationConsolidator
import com.rabbitc.aicompanion.core.data.LegacyLocalModelCleanup
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.memory.MemoryExtractor
import com.rabbitc.aicompanion.core.plugin.PluginManager
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.platform.GroupProactiveWorker
import com.rabbitc.aicompanion.platform.ProactiveWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口。
 *
 * 几件事：把「我的信息」交给 [UserPrefs]；起后台 Worker（主动消息 / 群聊离线推进）；
 * 冷启动清掉老版本遗留的本机模型（服务行 + 模型文件），见 [LegacyLocalModelCleanup]。
 *
 * 「我的信息」里的称呼要在后台（主动消息、群聊离线推进）读到，所以交给 [UserPrefs]。
 *
 * 另外在后台跑一次 [ConversationConsolidator]：单聊规定「一个角色一段会话」，
 * 老版本 / 旧备份带进来的多段会话在这里并成一段，界面永远只看得到最新那段。
 */
class CompanionApp : Application() {

    /** 应用级后台作用域：冷启动的收口任务不该跟着某个页面一起死。 */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 插件总控的进程级单例。所有页面 / Worker 共用同一份 LuaState 与设置缓存，
     * 避免出现两个 Manager 同时改一个插件的状态。
     */
    val pluginManager: PluginManager by lazy {
        PluginManager(this, AppDatabase.get(this))
    }

    override fun onCreate() {
        super.onCreate()
        UserPrefs.init(this)
        appScope.launch {
            val db = AppDatabase.get(this@CompanionApp)
            // 插件先于其他收口任务启动：内置插件展开 + 恢复用户开启的插件 + 注册工具
            runCatching { pluginManager.start() }
                .onFailure { android.util.Log.e("PluginManager", "start failed", it) }
            // 本机模型已下线：升级上来的设备在这里清掉遗留服务和模型文件，幂等可重复跑
            LegacyLocalModelCleanup.purgeProviders(db)
            LegacyLocalModelCleanup.purgeModelFiles(filesDir)
            ConversationConsolidator.merge(db)
            // 低可信度候选会一直堆在「待确认」里，冷启动时顺手清掉历史遗留
            db.memoryDao().deleteAllLowConfidencePending(MemoryExtractor.MIN_CONFIDENCE)
        }
        // 下面三件事以前挂在 MainActivity 上。首页改成独立 Activity 后，谁先被打开不确定
        // （通知点进来会直接落在聊天页），所以挪到这里，冷启动就一定执行到。
        ProactiveWorker.schedule(this, enabled = true)
        appScope.launch {
            GroupProactiveWorker.schedule(this@CompanionApp, GroupProactiveWorker.isEnabled(this@CompanionApp))
        }
        // 更新检查不放在这里：弹窗需要 Activity 上下文，改由主界面 MainActivity 触发
    }
}
