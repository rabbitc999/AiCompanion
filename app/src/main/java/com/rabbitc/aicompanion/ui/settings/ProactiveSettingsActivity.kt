package com.rabbitc.aicompanion.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.viewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.chat.ChatDisplayPolicy
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.mood.ProactivePolicy
import com.rabbitc.aicompanion.core.prompt.CareFrequency
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.summary.ChatSummarySettings
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.databinding.ActivityProactiveSettingsBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 聊天设置页（系统设置入口）：聊天显示 + 主动消息。
 *
 * 类名沿用 ProactiveSettingsActivity 不改（清单、跳转都认它），只是页面职能扩到「聊天设置」。
 * 这里和角色编辑页的「锁定关系」开关读写同一份全局 key，改哪边另一边都跟着变。
 */
class ProactiveSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProactiveSettingsBinding
    private val vm: SettingsViewModel by viewModels { SettingsViewModel.factory(this) }
    private val db by lazy { AppDatabase.get(this) }

    private var proactiveEnabled = false
    private var quietStart = 22
    private var quietEnd = 8
    private var hasNotifPermission = false

    /** 恢复勾选状态时不把「打开开关」的提示误弹出来。 */
    private var restoringChatMoodSwitch = false

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPermission = granted
        binding.permissionWarning.isVisible = !granted
        if (granted) vm.setProactive(true)
    }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityProactiveSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        hasNotifPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

        binding.proactiveSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == proactiveEnabled) return@setOnCheckedChangeListener
            if (checked) {
                warnTokenUsage(
                    title = "开启主动消息前请确认",
                    message = "开启后，角色会在后台定时检查并主动找你。即使你没有在聊天，也可能持续调用模型、默默消耗 Token。\n\n请确认你接受这笔费用，再谨慎开启。",
                    onConfirm = {
                        if (!hasNotifPermission) {
                            binding.proactiveSwitch.isChecked = false
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            vm.setProactive(true)
                        }
                    },
                    onCancel = { binding.proactiveSwitch.isChecked = false },
                )
            } else {
                vm.setProactive(false)
            }
        }

        binding.idleSlider.addOnChangeListener { _, value, fromUser ->
            val minutes = value.toInt()
            binding.idleLabel.text = idleText(minutes)
            if (fromUser) vm.setIdleMinutes(minutes)
        }

        binding.quietStartSlider.addOnChangeListener { _, value, fromUser ->
            binding.quietStartLabel.text = "开始 ${value.toInt()}:00"
            binding.quietLabel.text = "免打扰时段：${value.toInt()}:00 - $quietEnd:00"
            if (fromUser) vm.setQuietStart(value.toInt())
        }
        binding.quietEndSlider.addOnChangeListener { _, value, fromUser ->
            binding.quietEndLabel.text = "结束 ${value.toInt()}:00"
            binding.quietLabel.text = "免打扰时段：$quietStart:00 - ${value.toInt()}:00"
            if (fromUser) vm.setQuietEnd(value.toInt())
        }

        bindDisplaySwitch(
            binding.hideMoodHintsSwitch,
            ChatDisplayPolicy.KEY_HIDE_MOOD_HINTS,
            ChatDisplayPolicy.DEFAULT_HIDE_MOOD_HINTS,
        )
        bindDisplaySwitch(
            binding.showRelationKindSwitch,
            ChatDisplayPolicy.KEY_SHOW_RELATION_KIND,
            ChatDisplayPolicy.DEFAULT_SHOW_RELATION_KIND,
        )
        bindDisplaySwitch(
            binding.stripTrailingPunctuationSwitch,
            ChatDisplayPolicy.KEY_STRIP_TRAILING_PUNCTUATION,
            ChatDisplayPolicy.DEFAULT_STRIP_TRAILING_PUNCTUATION,
        )
        bindDisplaySwitch(binding.moodSwitch, ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD)
        bindDisplaySwitch(binding.lockSwitch, RelationPolicy.KEY_LOCKED, false)
        bindDisplaySwitch(binding.silenceSwitch, ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE)
        bindDisplaySwitch(
            binding.reduceCareSwitch,
            CareFrequency.KEY_ENABLED,
            CareFrequency.DEFAULT_ENABLED,
        )
        bindDisplaySwitch(
            binding.chatSummarySwitch,
            ChatSummarySettings.KEY_ENABLED,
            ChatSummarySettings.DEFAULT_ENABLED,
        )
        bindDisplaySwitch(
            binding.chatSummaryThinkingSwitch,
            ChatSummarySettings.KEY_THINKING,
            ChatSummarySettings.DEFAULT_THINKING,
        )
        loadDisplaySettings()
        // 心情卡显隐开关：只有用户主动「打开」时才弹确认框，取消则回滚开关，进本页不弹
        binding.showChatMoodSwitch.isChecked = UserPrefs.showChatMood(this)
        binding.showChatMoodSwitch.setOnCheckedChangeListener { _, checked ->
            if (restoringChatMoodSwitch) return@setOnCheckedChangeListener
            if (checked) {
                warnTokenUsage(
                    title = "打开心情显示前请确认",
                    message = "此刻的心情只是天气，不是给你的评分。",
                    confirmText = "确定",
                    onConfirm = { UserPrefs.setShowChatMood(this, true) },
                    onCancel = { binding.showChatMoodSwitch.isChecked = false },
                )
            } else {
                UserPrefs.setShowChatMood(this, false)
            }
        }

        observe()
    }

    /**
     * 页面重新回到前台时刷新数据或状态。
     * 回到前台时数据可能已被其他页面改动，需重新读取。
     */
    override fun onResume() {
        super.onResume()
        // 角色设置页改过同样的开关，回到这里要同步勾选状态
        loadDisplaySettings()
        val desired = UserPrefs.showChatMood(this)
        if (binding.showChatMoodSwitch.isChecked != desired) {
            restoringChatMoodSwitch = true
            binding.showChatMoodSwitch.isChecked = desired
            restoringChatMoodSwitch = false
        }
    }

    /** 只写库；勾选状态由 [loadDisplaySettings] 统一回填，避免和监听互相触发。 */
    private fun bindDisplaySwitch(
        view: com.google.android.material.materialswitch.MaterialSwitch,
        key: String,
        default: Boolean,
    ) {
        view.setOnCheckedChangeListener { _, checked ->
            lifecycleScope.launch {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    db.appSettingsDao().setBool(key, checked)
                }
            }
        }
    }

    /**
     * 加载Display设置。
     */
    private fun loadDisplaySettings() {
        lifecycleScope.launch {
            val s = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DisplaySettings(
                    mood = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_HIDE_MOOD_HINTS,
                        ChatDisplayPolicy.DEFAULT_HIDE_MOOD_HINTS,
                    ),
                    kind = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_SHOW_RELATION_KIND,
                        ChatDisplayPolicy.DEFAULT_SHOW_RELATION_KIND,
                    ),
                    stripPunctuation = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_STRIP_TRAILING_PUNCTUATION,
                        ChatDisplayPolicy.DEFAULT_STRIP_TRAILING_PUNCTUATION,
                    ),
                    moodEnabled = db.appSettingsDao().getBool(
                        ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD,
                    ),
                    locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false),
                    silenceEnabled = db.appSettingsDao().getBool(
                        ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE,
                    ),
                    reduceCare = db.appSettingsDao().getBool(
                        CareFrequency.KEY_ENABLED,
                        CareFrequency.DEFAULT_ENABLED,
                    ),
                    summary = db.appSettingsDao().getBool(
                        ChatSummarySettings.KEY_ENABLED, ChatSummarySettings.DEFAULT_ENABLED,
                    ),
                    summaryThinking = db.appSettingsDao().getBool(
                        ChatSummarySettings.KEY_THINKING, ChatSummarySettings.DEFAULT_THINKING,
                    ),
                )
            }
            binding.hideMoodHintsSwitch.isChecked = s.mood
            binding.showRelationKindSwitch.isChecked = s.kind
            binding.stripTrailingPunctuationSwitch.isChecked = s.stripPunctuation
            binding.moodSwitch.isChecked = s.moodEnabled
            binding.lockSwitch.isChecked = s.locked
            binding.silenceSwitch.isChecked = s.silenceEnabled
            binding.reduceCareSwitch.isChecked = s.reduceCare
            binding.chatSummarySwitch.isChecked = s.summary
            binding.chatSummaryThinkingSwitch.isChecked = s.summaryThinking
        }
    }

    /**
     * DisplaySettings 类。
     */
    private data class DisplaySettings(
        val mood: Boolean,
        val kind: Boolean,
        val stripPunctuation: Boolean,
        val moodEnabled: Boolean,
        val locked: Boolean,
        val silenceEnabled: Boolean,
        val reduceCare: Boolean,
        val summary: Boolean,
        val summaryThinking: Boolean,
    )

    /**
     * 订阅 LiveData/StateFlow 的变化以刷新界面。
     */
    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.proactiveEnabled.collect {
                        proactiveEnabled = it
                        binding.proactiveSwitch.isChecked = it
                        binding.proactiveBox.isVisible = it
                        binding.permissionWarning.isVisible = it && !hasNotifPermission
                    }
                }
                launch {
                    vm.idleMinutes.collect {
                        binding.idleSlider.value = it.toFloat().coerceIn(15f, 2880f)
                        binding.idleLabel.text = idleText(it)
                    }
                }
                launch {
                    vm.quietStart.collect {
                        quietStart = it
                        binding.quietStartSlider.value = it.toFloat().coerceIn(0f, 23f)
                        binding.quietStartLabel.text = "开始 $it:00"
                        binding.quietLabel.text = "免打扰时段：$it:00 - $quietEnd:00"
                    }
                }
                launch {
                    vm.quietEnd.collect {
                        quietEnd = it
                        binding.quietEndSlider.value = it.toFloat().coerceIn(0f, 23f)
                        binding.quietEndLabel.text = "结束 $it:00"
                        binding.quietLabel.text = "免打扰时段：$quietStart:00 - $it:00"
                    }
                }
            }
        }
    }

    /**
     * 二次确认框：主动消息与「显示 Ta 的心情」共用同一套样式（标题 + 说明 + 确定 / 取消）。
     *
     * 只在用户点确定后才落偏好；点取消由调用方把开关回滚，避免界面和状态不一致。
     *
     * @param title 标题
     * @param message 消息
     * @param confirmText 确定按钮文案，默认沿用主动消息的「仍要开启」
     * @param onConfirm 确认回调
     * @param onCancel 取消回调
     */
    private fun warnTokenUsage(
        title: String,
        message: String,
        confirmText: String = "仍要开启",
        onConfirm: () -> Unit,
        onCancel: () -> Unit,
    ) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(confirmText) { _, _ -> onConfirm() }
            .setNegativeButton("取消") { _, _ -> onCancel() }
            .show()
    }

    /**
     * idle文本相关处理。
     *
     * @param minutes minutes
     * @return String 类型结果
     */
    private fun idleText(minutes: Int): String = when {
        minutes < 60 -> "安静 $minutes 分钟后主动发消息"
        minutes % 60 == 0 -> "安静 ${minutes / 60} 小时后主动发消息"
        else -> "安静 ${minutes / 60} 小时 ${minutes % 60} 分钟后主动发消息"
    }
}
