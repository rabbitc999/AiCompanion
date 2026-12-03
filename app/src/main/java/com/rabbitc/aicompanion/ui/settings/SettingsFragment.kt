package com.rabbitc.aicompanion.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.databinding.FragmentSettingsBinding
import com.rabbitc.aicompanion.core.update.UpdateChecker
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.platform.GroupProactiveWorker
import com.rabbitc.aicompanion.platform.ProactiveWorker
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import com.rabbitc.aicompanion.ui.group.DebugGroupFixture
import com.rabbitc.aicompanion.ui.group.GroupTrialActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页：记忆 / 画像 / 数据中心三个入口同处一行，
 * 另有主动消息（空闲时长 + 免打扰时段 + 通知权限）与本地数据清除。
 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val vm: SettingsViewModel by viewModels { SettingsViewModel.factory(requireContext()) }

    /** 正在请求 GitHub，避免连点。 */
    private var checkingUpdate = false

    private var proactiveEnabled = false
    private var idleMinutes = 8 * 60
    private var quietStart = 22
    private var quietEnd = 8
    private var hasNotifPermission = false

    /** 选一张图当「我」的头像：裁成正方形后存本地私有目录。 */
    private val avatarPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { UserAvatarStore.save(appContext, uri) }
            renderAvatar()
            if (!saved) {
                Toast.makeText(appContext, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPermission = granted
        binding.permissionWarning.isVisible = !granted
        if (granted) vm.setProactive(true)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        MetroInsets.padHead(binding.headBar)
        hasNotifPermission = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

        binding.btnMemory.setOnClickListener { findNavController().navigate(R.id.memoryFragment) }
        binding.btnSoul.setOnClickListener { findNavController().navigate(R.id.soulFragment) }
        // 我的性别：存 SharedPreferences，注入 prompt 时读它决定角色怎么称呼我
        fillUserGender()

        binding.btnShare.setOnClickListener {
            startActivity(com.rabbitc.aicompanion.ui.share.ShareActivity.intent(requireContext()))
        }
        binding.btnDataCenter.setOnClickListener { findNavController().navigate(R.id.dataCenterFragment) }

        binding.proactiveSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == proactiveEnabled) return@setOnCheckedChangeListener
            if (checked && !hasNotifPermission) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                binding.proactiveSwitch.isChecked = false
            } else {
                vm.setProactive(checked)
            }
        }

        binding.idleSlider.addOnChangeListener { _, value, fromUser ->
            val minutes = value.toInt()
            binding.idleLabel.text = idleText(minutes)
            if (fromUser) vm.setIdleMinutes(minutes)
        }

        // 调试入口只在 debug 包出现，正式发行版自动隐藏
        binding.testProactiveRow.isVisible = BuildConfig.DEBUG
        binding.btnTestProactive.setOnClickListener {
            if (!hasNotifPermission) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            ProactiveWorker.triggerTest(requireContext(), delaySeconds = 30L)
            Toast.makeText(
                requireContext(),
                "已安排 30 秒后触发一次：安静 30 秒即当作闲置，会给角色发一条主动消息",
                Toast.LENGTH_LONG,
            ).show()
        }

        // 群聊试跑：同样只在 debug 包出现（AGENTS.md §11.11 的 M0 验收工具）
        binding.groupTrialCard.isVisible = BuildConfig.DEBUG
        binding.btnGroupTrial.setOnClickListener {
            startActivity(GroupTrialActivity.intent(requireContext()))
        }
        binding.btnGroupSeed.setOnClickListener {
            val appContext = requireContext().applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                val text = runCatching { DebugGroupFixture.installSeed(appContext) }
                    .getOrElse { "换入失败：" }
                binding.fixtureStatus.isVisible = true
                binding.fixtureStatus.text = text + "（现在请彻底退出应用再打开）"
            }
        }
        binding.btnGroupWorkerTest.setOnClickListener {
            GroupProactiveWorker.triggerTest(requireContext())
            Toast.makeText(requireContext(), "已安排：安静 1 分钟当作条件满足，立刻让群聊一次", Toast.LENGTH_LONG).show()
        }
        binding.btnGroupFixture.setOnClickListener {
            val appContext = requireContext().applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                val text = runCatching { DebugGroupFixture.install(appContext) }
                    .getOrElse { "装入失败：${it.message}" }
                binding.fixtureStatus.isVisible = true
                binding.fixtureStatus.text = text
            }
        }
        // 群聊离线推进：默认关闭，打开时把「会在后台消耗额度」说清楚
        binding.groupProactiveSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == vm.groupProactiveEnabled.value) return@setOnCheckedChangeListener
            if (checked) {
                MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
                    .setTitle("打开群聊离线推进？")
                    .setMessage(
                        "你不在的时候，群会在后台慢慢继续聊：每 15 分钟最多检查一次，" +
                            "群安静超过设定时长才让群里再说 1～2 句，然后发通知。\n\n" +
                            "这会在后台消耗模型额度，且受免打扰时段约束。",
                    )
                    .setPositiveButton("打开") { _, _ ->
                        vm.setGroupProactive(true)
                        GroupProactiveWorker.schedule(requireContext(), enabled = true)
                    }
                    .setNegativeButton("取消") { _, _ -> binding.groupProactiveSwitch.isChecked = false }
                    .show()
            } else {
                vm.setGroupProactive(false)
                GroupProactiveWorker.schedule(requireContext(), enabled = false)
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

        binding.avatarRow.setOnClickListener {
            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnResetAvatar.setOnClickListener {
            UserAvatarStore.reset(requireContext())
            renderAvatar()
        }
        binding.btnClearAll.setOnClickListener { confirmClear() }

        binding.versionText.text = "陪伴Ta v${BuildConfig.VERSION_NAME}"
        binding.updateStatus.text = "当前版本 v${BuildConfig.VERSION_NAME}"
        binding.updateAutoSwitch.isChecked = UpdateChecker.isEnabled(requireContext())
        binding.updateAutoSwitch.setOnCheckedChangeListener { _, checked ->
            UpdateChecker.setEnabled(requireContext(), checked)
            binding.btnCheckUpdate.isEnabled = checked
            if (!checked) binding.updateStatus.text = "自动检查已关闭，只能手动检查"
        }
        binding.btnCheckUpdate.isEnabled = UpdateChecker.isEnabled(requireContext())
        binding.btnCheckUpdate.setOnClickListener { checkUpdate(manual = true) }
        renderAvatar()

        observe()
    }

    /**
     * 检查更新。手动与启动共用一条路径，区别只在于手动会给一次 Toast，
     * 免得用户点了「检查」却以为没反应（状态那一行字变化太轻微）。
     */
    private fun checkUpdate(manual: Boolean) {
        if (checkingUpdate) return
        val ctx = context ?: return
        checkingUpdate = true
        binding.btnCheckUpdate.isEnabled = false
        binding.updateStatus.text = "正在检查…"
        viewLifecycleOwner.lifecycleScope.launch {
            val result = UpdateChecker.check(ctx)
            UpdateChecker.markChecked(ctx)
            checkingUpdate = false
            val b = _binding ?: return@launch
            b.btnCheckUpdate.isEnabled = UpdateChecker.isEnabled(ctx)
            when (result) {
                is UpdateChecker.Result.Newer -> {
                    b.updateStatus.text = "发现新版本 ${result.version}"
                    UpdateChecker.showDialog(ctx, result)
                }
                is UpdateChecker.Result.Latest -> b.updateStatus.text = "已是最新版本 v${result.version}"
                UpdateChecker.Result.NoRelease -> b.updateStatus.text = "还没有发布过发行版"
                is UpdateChecker.Result.Failed -> b.updateStatus.text = "检查失败：${result.reason}"
            }
            if (manual) Toast.makeText(ctx, b.updateStatus.text, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 我的性别。存在 `local_ui` 那一组偏好里（和用户头像同一个 prefs），
     * 不跟任何角色的关系绑定——它描述的是「我」，不是某段关系。
     */
    private fun fillUserGender() {
        val prefs = requireContext().getSharedPreferences("local_ui", android.content.Context.MODE_PRIVATE)
        var current = com.rabbitc.aicompanion.ui.avatar.Gender.fromKey(prefs.getString(KEY_USER_GENDER, null))

        binding.userGenderGroup.removeAllViews()
        com.rabbitc.aicompanion.ui.avatar.Gender.entries.forEach { g ->
            val chip = com.google.android.material.chip.Chip(requireContext())
            chip.text = g.label
            chip.isCheckable = true
            chip.isChecked = g == current
            chip.setChipBackgroundColorResource(R.color.qq_blue_soft)
            chip.isChipIconVisible = false
            chip.setOnClickListener {
                current = g
                binding.userGenderGroup.check(chip.id)
                prefs.edit().putString(KEY_USER_GENDER, g.name).apply()
            }
            binding.userGenderGroup.addView(chip)
        }
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.proactiveEnabled.collect {
                        proactiveEnabled = it
                        binding.proactiveSwitch.isChecked = it
                        binding.proactiveBox.isVisible = it
                        binding.permissionWarning.isVisible = it && !hasNotifPermission
                    }
                }
                launch {
                    // 群聊离线推进：开关打开后要把「安静多久 / 免打扰时段」露出来。
                    // 之前这里**根本没订阅**，groupProactiveBox 在 layout 里写的是 gone，
                    // 于是开关能打开但下面的配置永远不出现——用户点开也看不到设置。
                    vm.groupProactiveEnabled.collect {
                        binding.groupProactiveSwitch.isChecked = it
                        binding.groupProactiveBox.isVisible = it
                    }
                }
                launch {
                    vm.idleMinutes.collect {
                        idleMinutes = it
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

    /** 群安静时长的展示。 */
    private fun groupIdleText(minutes: Int): String = when {
        minutes < 60 -> "群安静 $minutes 分钟后继续聊"
        minutes % 60 == 0 -> "群安静 ${minutes / 60} 小时后继续聊"
        else -> "群安静 ${minutes / 60} 小时 ${minutes % 60} 分钟后继续聊"
    }

    /** 空闲阈值的展示：不足 1 小时说分钟，整小时说小时，其余说「X 小时 Y 分」。 */
    private fun idleText(minutes: Int): String = when {
        minutes < 60 -> "安静 $minutes 分钟后主动发消息"
        minutes % 60 == 0 -> "安静 ${minutes / 60} 小时后主动发消息"
        else -> "安静 ${minutes / 60} 小时 ${minutes % 60} 分钟后主动发消息"
    }

    private fun renderAvatar() {
        val ctx = context ?: return
        val custom = UserAvatarStore.hasCustom(ctx)
        UserAvatarStore.bind(binding.userAvatar, ctx)
        binding.avatarState.text = if (custom) "已自定义" else "默认头像"
        binding.avatarHint.text = if (custom) {
            "点这里可以换一张，只保存在本机"
        } else {
            "点这里上传自己的图片，只保存在本机"
        }
        binding.btnResetAvatar.isVisible = custom
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("确认清除？")
            .setMessage("将删除所有角色、会话、消息、记忆、画像、附件与 AI 服务配置，且无法通过应用界面恢复。")
            .setPositiveButton("彻底清除") { _, _ ->
                vm.clearAll {
                    UserAvatarStore.clear(requireContext())
                    renderAvatar()
                    binding.clearedText.isVisible = true
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val KEY_USER_GENDER = "user_gender"
    }
}
