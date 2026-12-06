package com.rabbitc.aicompanion

import android.app.Application
import com.rabbitc.aicompanion.core.data.ConversationConsolidator
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.local.LocalModels
import com.rabbitc.aicompanion.core.memory.MemoryExtractor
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
 * 三件事：把本机模型的目录交给 [LocalModels]；把「我的信息」交给 [UserPrefs]；
 * 起后台 Worker（主动消息 / 群聊离线推进）。推理和后台 Worker 都可能在
 * 界面还没打开时就用到模型路径，所以这件事必须在 Application 里做，不能挂在 Activity 上。
 *
 * 「我的信息」里的称呼也要在后台（主动消息、群聊离线推进）读到，同理交给 [UserPrefs]。
 *
 * 另外在后台跑一次 [ConversationConsolidator]：单聊规定「一个角色一段会话」，
 * 老版本 / 旧备份带进来的多段会话在这里并成一段，界面永远只看得到最新那段。
 */
class CompanionApp : Application() {

    /** 应用级后台作用域：冷启动的收口任务不该跟着某个页面一起死。 */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        LocalModels.init(this)
        UserPrefs.init(this)
        appScope.launch {
            val db = AppDatabase.get(this@CompanionApp)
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
        // 更新检查不放在这里：弹窗需要 Activity 上下文，改由主界面 ConversationListActivity 触发
    }
}
