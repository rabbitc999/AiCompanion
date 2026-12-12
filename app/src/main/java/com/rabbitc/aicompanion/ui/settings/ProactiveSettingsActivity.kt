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
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.soul.SoulUpdater
import com.rabbitc.aicompanion.core.summary.ChatSummarySettings
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityProactiveSettingsBinding
import com.rabbitc.aicompanion.platform.GroupProactiveWorker
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 聊天设置页（系统设置入口）：聊天显示 + 主动消息 + 群聊离线推进。
 *
 * 类名沿用 ProactiveSettingsActivity 不改（清单、跳转都认它），只是页面职能扩到「聊天设置」。
 * 这里和关系页的「聊天设置」卡片读写同一份全局 key，改哪边另一边都跟着变。
 */
class ProactiveSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProactiveSettingsBinding
    private val vm: SettingsViewModel by viewModels { SettingsViewModel.factory(this) }
    private val db by lazy { AppDatabase.get(this) }

    private var proactiveEnabled = false
    private var quietStart = 22
    private var quietEnd = 8
    private var hasNotifPermission = false

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPermission = granted
        binding.permissionWarning.isVisible = !granted
        if (granted) vm.setProactive(true)
    }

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

        binding.groupProactiveSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == vm.groupProactiveEnabled.value) return@setOnCheckedChangeListener
            if (checked) {
                warnTokenUsage(
                    title = "开启群聊自动聊天前请确认",
                    message = "开启后，群会在你不在的时候于后台慢慢继续聊：每 15 分钟最多检查一次，" +
                        "群安静超过设定时长才让群里再说 1～2 句，然后发通知。\n\n" +
                        "这意味着即使你不看手机，也可能持续调用模型、默默消耗 Token。" +
                        "请确认你接受这笔费用，再谨慎开启。",
                    onConfirm = {
                        vm.setGroupProactive(true)
                        GroupProactiveWorker.schedule(this, enabled = true)
                    },
                    onCancel = { binding.groupProactiveSwitch.isChecked = false },
                )
            } else {
                vm.setGroupProactive(false)
                GroupProactiveWorker.schedule(this, enabled = false)
            }
        }
        binding.groupIdleSlider.addOnChangeListener { _, value, fromUser ->
            binding.groupIdleLabel.text = groupIdleText(value.toInt())
            if (fromUser) vm.setGroupIdleMinutes(value.toInt())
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
            binding.hideAffinityHintsSwitch,
            ChatDisplayPolicy.KEY_HIDE_AFFINITY_HINTS,
            ChatDisplayPolicy.DEFAULT_HIDE_AFFINITY_HINTS,
        )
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
        bindDisplaySwitch(binding.comfortSwitch, ProactivePolicy.KEY_COMFORT_ENABLED, ProactivePolicy.DEFAULT_COMFORT)
        bindDisplaySwitch(binding.lockSwitch, RelationPolicy.KEY_LOCKED, false)
        bindDisplaySwitch(binding.silenceSwitch, ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE)
        bindDisplaySwitch(binding.autoMemorySwitch, "auto_memory_learn", true)
        bindDisplaySwitch(binding.soulEnabledSwitch, "soul_enabled", false)
        bindDisplaySwitch(binding.soulAutoUpdateSwitch, SoulUpdater.KEY_AUTO, false)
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

        observe()
    }

    override fun onResume() {
        super.onResume()
        // 关系页改过同样的开关，回到这里要同步勾选状态
        loadDisplaySettings()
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

    private fun loadDisplaySettings() {
        lifecycleScope.launch {
            val s = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DisplaySettings(
                    affinity = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_HIDE_AFFINITY_HINTS,
                        ChatDisplayPolicy.DEFAULT_HIDE_AFFINITY_HINTS,
                    ),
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
                    comfortEnabled = db.appSettingsDao().getBool(
                        ProactivePolicy.KEY_COMFORT_ENABLED, ProactivePolicy.DEFAULT_COMFORT,
                    ),
                    locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false),
                    silenceEnabled = db.appSettingsDao().getBool(
                        ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE,
                    ),
                    autoMemory = db.appSettingsDao().getBool("auto_memory_learn", true),
                    soulEnabled = db.appSettingsDao().getBool("soul_enabled", false),
                    soulAuto = db.appSettingsDao().getBool(SoulUpdater.KEY_AUTO, false),
                    summary = db.appSettingsDao().getBool(
                        ChatSummarySettings.KEY_ENABLED, ChatSummarySettings.DEFAULT_ENABLED,
                    ),
                    summaryThinking = db.appSettingsDao().getBool(
                        ChatSummarySettings.KEY_THINKING, ChatSummarySettings.DEFAULT_THINKING,
                    ),
                )
            }
            binding.hideAffinityHintsSwitch.isChecked = s.affinity
            binding.hideMoodHintsSwitch.isChecked = s.mood
            binding.showRelationKindSwitch.isChecked = s.kind
            binding.stripTrailingPunctuationSwitch.isChecked = s.stripPunctuation
            binding.moodSwitch.isChecked = s.moodEnabled
            binding.comfortSwitch.isChecked = s.comfortEnabled
            binding.lockSwitch.isChecked = s.locked
            binding.silenceSwitch.isChecked = s.silenceEnabled
            binding.autoMemorySwitch.isChecked = s.autoMemory
            binding.soulEnabledSwitch.isChecked = s.soulEnabled
            binding.soulAutoUpdateSwitch.isChecked = s.soulAuto
            binding.chatSummarySwitch.isChecked = s.summary
            binding.chatSummaryThinkingSwitch.isChecked = s.summaryThinking
        }
    }

    private data class DisplaySettings(
        val affinity: Boolean,
        val mood: Boolean,
        val kind: Boolean,
        val stripPunctuation: Boolean,
        val moodEnabled: Boolean,
        val comfortEnabled: Boolean,
        val locked: Boolean,
        val silenceEnabled: Boolean,
        val autoMemory: Boolean,
        val soulEnabled: Boolean,
        val soulAuto: Boolean,
        val summary: Boolean,
        val summaryThinking: Boolean,
    )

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
                    vm.groupProactiveEnabled.collect {
                        binding.groupProactiveSwitch.isChecked = it
                        binding.groupProactiveBox.isVisible = it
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

    private fun warnTokenUsage(title: String, message: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("仍要开启") { _, _ -> onConfirm() }
            .setNegativeButton("取消") { _, _ -> onCancel() }
            .show()
    }

    private fun groupIdleText(minutes: Int): String = when {
        minutes < 60 -> "群安静 $minutes 分钟后继续聊"
        minutes % 60 == 0 -> "群安静 ${minutes / 60} 小时后继续聊"
        else -> "群安静 ${minutes / 60} 小时 ${minutes % 60} 分钟后继续聊"
    }

    private fun idleText(minutes: Int): String = when {
        minutes < 60 -> "安静 $minutes 分钟后主动发消息"
        minutes % 60 == 0 -> "安静 ${minutes / 60} 小时后主动发消息"
        else -> "安静 ${minutes / 60} 小时 ${minutes % 60} 分钟后主动发消息"
    }
}
