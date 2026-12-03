package com.rabbitc.aicompanion

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.rabbitc.aicompanion.databinding.ActivityMainBinding
import com.rabbitc.aicompanion.core.update.UpdateChecker
import com.rabbitc.aicompanion.platform.GroupProactiveWorker
import com.rabbitc.aicompanion.platform.ProactiveWorker

/**
 * 主 Activity：承载 6 个 Fragment 的导航图与 Metro 底栏。
 * UI 结构全部在 `res/layout/activity_main.xml` 中，这里只做导航绑定与系统栏适配。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    /** 当前是否停在四个主页面之一（记忆 / 画像 / 数据中心是二级页，不显示底栏）。 */
    private var isMainDestination = false

    /** 输入法是否弹起：弹起时隐藏底栏，让聊天输入框直接贴住键盘。 */
    private var imeVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15 起全屏绘制是强制的，这里显式声明，并自行处理系统栏内边距
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // 主动消息定期检查（Worker 内部会读取开关与免打扰时段）
        ProactiveWorker.schedule(this, enabled = true)
        // 群聊离线推进：默认关闭，开关在设置页「群聊」卡片（会消耗额度）
        lifecycleScope.launch {
            GroupProactiveWorker.schedule(this@MainActivity, GroupProactiveWorker.isEnabled(this@MainActivity))
        }
        // 启动时静默检查更新（开关关着、一天内查过、或该版本已提示过都不会打扰）
        UpdateChecker.checkOnLaunch(this)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val navHost = supportFragmentManager.findFragmentById(R.id.navHost) as NavHostFragment
        val navController = navHost.navController
        binding.bottomNav.setupWithNavController(navController)

        navController.addOnDestinationChangedListener { _, destination, _ ->
            isMainDestination = destination.id in MAIN_DESTINATIONS
            applyBarVisibility()
        }

        // 从聊天页（独立 Activity）跳进来时，直接落到指定二级页
        consumeNavTarget(navController)

        // 底部导航栏区域用 root 底色（qq_card）填充，页面内容在上方
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            imeVisible = ime > bars.bottom
            applyBarVisibility()
            insets
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val navHost = supportFragmentManager.findFragmentById(R.id.navHost) as NavHostFragment
        consumeNavTarget(navHost.navController)
    }

    private fun consumeNavTarget(navController: androidx.navigation.NavController) {
        val target = intent.getIntExtra(EXTRA_NAV_TARGET, 0)
        if (target == 0) return
        intent.removeExtra(EXTRA_NAV_TARGET)
        runCatching {
            if (navController.currentDestination?.id != target) navController.navigate(target)
        }
    }

    private fun applyBarVisibility() {
        val show = isMainDestination && !imeVisible
        binding.bottomNav.isVisible = show
        binding.bottomNavDivider.isVisible = show
    }

    companion object {
        private const val EXTRA_NAV_TARGET = "nav_target"

        /** 供独立 Activity（如聊天页）跳回主界面的二级页。 */
        fun intentTo(context: Context, destinationId: Int): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_NAV_TARGET, destinationId)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        val MAIN_DESTINATIONS = setOf(
            R.id.conversationListFragment,
            R.id.companionsFragment,
            R.id.providersFragment,
            R.id.settingsFragment,
        )
    }
}
