package com.rabbitc.aicompanion.ui.onboarding

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.RecentMessageCache
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.ui.chat.ChatBackgrounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * 启动页：聊天背景色光晕 + 手机聊天页面（矢量手机框 + 超分兔子 PNG）+ 手写体应用名（矢量字形，无字体文件依赖）。
 *
 * 配色口径：跟「聊天背景」走，不跟主题配色走。樱花主题配浅灰 / 自定义聊天背景时
 * 显示蓝色渐变是约定，不是串色；只有聊天背景选了粉 / 绿 / 紫渐变才换对应色。
 *
 * 停留时间 = max(最短展示 5 秒, 缓存预热完成)。预加载在后台跑，不阻塞 UI：
 * 把每个会话最近 [RecentMessageCache.PRELOAD_LIMIT] 条消息读进内存，供聊天页 / 查找页首帧加速。
 * 两者都满足后进 [OnboardingActivity]——它内部按 seen 标记决定显示引导还是直接进首页。
 */
class SplashActivity : AppCompatActivity() {

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须在 super.onCreate() 前定色：布局里的 ?attr/mcBubble、?attr/mcAccentSoft
        // 一旦 inflate 就固化，事后再 applyStyle 这一帧不会变色。这里只读聊天背景设置，
        // 不读 ThemeStyle.current()——主题配色和启动页配色是两套独立设置。
        @StyleRes val overlay = runBlocking(Dispatchers.IO) {
            runCatching {
                val db = AppDatabase.get(applicationContext)
                ChatBackgrounds.splashOverlay(
                    ChatBackgrounds.readIndex { key -> db.appSettingsDao().get(key)?.value },
                )
            }.getOrDefault(R.style.ThemeOverlay_Companion_Sky)
        }
        theme.applyStyle(overlay, true)

        // 先设白色窗口背景，避免冷启动第一帧黑/主题未生效的闪烁。
        window.setBackgroundDrawableResource(android.R.color.white)
        super.onCreate(savedInstanceState)
        // overlay 会带上主题色的状态栏；启动页仍保持白底，别被染成粉/紫。
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        supportActionBar?.hide()
        setContentView(R.layout.activity_splash)

        lifecycleScope.launch {
            // 并行跑「最短展示」与「缓存预热」，取较慢者
            coroutineScope {
                val minimum = async { delay(MIN_DISPLAY_MS) }
                val preload = async(Dispatchers.IO) {
                    runCatching { RecentMessageCache.preload(AppDatabase.get(applicationContext)) }
                }
                awaitAll(minimum, preload)
            }
            startActivity(Intent(this@SplashActivity, OnboardingActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }
    }

    companion object {
        /** 最短展示时长：加载再快也停留 5 秒。 */
        private const val MIN_DISPLAY_MS = 5_000L
    }
}
