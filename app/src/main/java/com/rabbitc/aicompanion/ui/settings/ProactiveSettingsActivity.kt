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
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityProactiveSettingsBinding
import com.rabbitc.aicompanion.platform.GroupProactiveWorker
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/** 主动消息独立设置页：单聊主动消息 + 群聊离线推进。 */
class ProactiveSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProactiveSettingsBinding
    private val vm: SettingsViewModel by viewModels { SettingsViewModel.factory(this) }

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

        observe()
    }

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
