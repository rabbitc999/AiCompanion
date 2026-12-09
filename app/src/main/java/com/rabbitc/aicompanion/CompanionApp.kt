package com.rabbitc.aicompanion

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.rabbitc.aicompanion.core.ai.LowBalanceWatcher
import com.rabbitc.aicompanion.core.data.ConversationConsolidator
import com.rabbitc.aicompanion.core.data.LegacyLocalModelCleanup
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.location.LocationRepository
import com.rabbitc.aicompanion.core.memory.MemoryExtractor
import com.rabbitc.aicompanion.core.plugin.PluginManager
import com.rabbitc.aicompanion.core.security.AndroidApiKeyVault
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.platform.GroupProactiveWorker
import com.rabbitc.aicompanion.platform.ProactiveWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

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

    companion object {
        /** 与 assets/plugins/location-weather/manifest.json 的 id 一致。 */
        private const val LOCATION_WEATHER_PLUGIN_ID = "location-weather"
    }

    /** 应用级后台作用域：冷启动的收口任务不该跟着某个页面一起死。 */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 聊天页 ViewModel 的宿主：挂在 Application 上，不随 Activity 退出被清掉。
     *
     * 这样「正在接收的 AI 回复」跟着应用活，退出对话页、切到首页、按 Home 都不会
     * 取消 viewModelScope 里的流式请求；回到聊天页也还是同一个 VM，临时气泡能接着长。
     * 每个角色 / 群聊用不同的 key，互不串状态。进程被系统回收时仍会中断——这属于
     * Android 进程生命周期，不是页面主动停止。
     */
    private val chatViewModelStore = ViewModelStore()
    val chatViewModelStoreOwner: ViewModelStoreOwner = object : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore get() = this@CompanionApp.chatViewModelStore
    }

    /**
     * 插件总控的进程级单例。所有页面 / Worker 共用同一份 LuaState 与设置缓存，
     * 避免出现两个 Manager 同时改一个插件的状态。
     */
    val pluginManager: PluginManager by lazy {
        PluginManager(this, AppDatabase.get(this))
    }

    /**
     * 冷启动扫出的「余额见底的服务」。主界面 STARTED 时读一次弹温暖提醒；
     * 用 seq 让它只弹一次（切页面回来不会重复打扰），详见 MainActivity。
     */
    data class LowBalanceNotice(val seq: Long, val services: List<LowBalanceWatcher.LowService>)
    private val _lowBalance = MutableStateFlow(LowBalanceNotice(0L, emptyList()))
    val lowBalance: StateFlow<LowBalanceNotice> = _lowBalance.asStateFlow()
    private var lowBalanceSeq = 0L

    /** 余额扫描只跑一次。触发时机交给 MainActivity 首屏渲染后，这里用幂等兜底。 */
    private val lowBalanceScanned = AtomicBoolean(false)

    /**
     * 扫一次在用服务的余额，见底就让主界面温柔提醒投喂。
     *
     * 不在 onCreate 里跑：每次查询是同步阻塞网络调用（readTimeout 最高 60s），冷启动就跟
     * 收口任务、首页人物列表抢 IO 线程池，会让人物列表显示变慢。改由 MainActivity 在
     * 人物列表首屏渲染完成后调用。结果仍写回 [lowBalance]，由主界面订阅弹窗。
     */
    fun ensureLowBalanceScan() {
        if (!lowBalanceScanned.compareAndSet(false, true)) return
        appScope.launch {
            val db = AppDatabase.get(this@CompanionApp)
            runCatching { LowBalanceWatcher.scan(db, AndroidApiKeyVault()) }
                .onSuccess { lows ->
                    if (lows.isNotEmpty()) {
                        lowBalanceSeq += 1
                        _lowBalance.value = LowBalanceNotice(lowBalanceSeq, lows)
                    }
                }
        }
    }

    override fun onCreate() {
        super.onCreate()
        UserPrefs.init(this)
        appScope.launch {
            val db = AppDatabase.get(this@CompanionApp)
            // 插件先于其他收口任务启动：内置插件展开 + 恢复用户开启的插件 + 注册工具
            runCatching { pluginManager.start() }
                .onFailure { android.util.Log.e("PluginManager", "start failed", it) }
            // 位置天气从设置页开关迁到插件：老用户开关还开着但插件没启用，补启用一次，
            // 免得升级后悄悄丢了能力。幂等：插件已开就什么都不做。
            runCatching {
                if (LocationRepository.isEnabled(this@CompanionApp) &&
                    !pluginManager.isEnabled(LOCATION_WEATHER_PLUGIN_ID) &&
                    pluginManager.allManifests().any { it.id == LOCATION_WEATHER_PLUGIN_ID }
                ) {
                    pluginManager.enable(LOCATION_WEATHER_PLUGIN_ID)
                }
            }.onFailure { android.util.Log.e("LocationWeatherMigration", "migrate failed", it) }
            // 本机模型已下线：升级上来的设备在这里清掉遗留服务和模型文件，幂等可重复跑
            LegacyLocalModelCleanup.purgeProviders(db)
            LegacyLocalModelCleanup.purgeModelFiles(filesDir)
            ConversationConsolidator.merge(db)
            // 历史消息分段只在 Room v15→v16 迁移里做一次，迁移完成后不再扫描
            // 低可信度候选会一直堆在「待确认」里，冷启动时顺手清掉历史遗留
            db.memoryDao().deleteAllLowConfidencePending(MemoryExtractor.MIN_CAPTURE_CONFIDENCE)
        }
        // 余额扫描不在这里跑：它是同步阻塞网络调用，会跟首页人物列表抢 IO 线程池拖慢首屏。
        // 改由 MainActivity 在人物列表首屏渲染后调用 ensureLowBalanceScan()（幂等）。
        // 下面三件事以前挂在 MainActivity 上。首页改成独立 Activity 后，谁先被打开不确定
        // （通知点进来会直接落在聊天页），所以挪到这里，冷启动就一定执行到。
        ProactiveWorker.schedule(this, enabled = true)
        appScope.launch {
            GroupProactiveWorker.schedule(this@CompanionApp, GroupProactiveWorker.isEnabled(this@CompanionApp))
        }
        // 更新检查不放在这里：弹窗需要 Activity 上下文，改由主界面 MainActivity 触发
    }
}
