package com.rabbitc.aicompanion.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity.RESULT_OK
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.update.UpdateChecker
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.databinding.ActivitySettingsBinding
import com.rabbitc.aicompanion.platform.GroupProactiveWorker
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarCropActivity
import com.rabbitc.aicompanion.ui.avatar.GenderPicker
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import com.rabbitc.aicompanion.ui.data.DataCenterActivity
import com.rabbitc.aicompanion.ui.group.DebugGroupFixture
import com.rabbitc.aicompanion.ui.group.GroupTrialActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页：我的信息 / 主动消息 / AI 服务 / 数据中心 / 分享 / 更新 / 关于。
 *
 * 原来挂在首页的导航图里当 Fragment。改独立 Activity 是因为它是一级设置入口：
 * 从聊天页、从首页都能进来，返回语义应当是「关掉设置」，而不是「在某个导航栈里退一步」；
 * 首页也不再是它的宿主，两者可以互不依赖地被打开。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    private val vm: SettingsViewModel by viewModels { SettingsViewModel.factory(this) }

    /** 正在请求 GitHub，避免连点。 */
    private var checkingUpdate = false

    private var proactiveEnabled = false
    private var idleMinutes = 8 * 60
    private var quietStart = 22
    private var quietEnd = 8
    private var hasNotifPermission = false

    /** 选一张图当「我」的头像：先交给裁剪页确认构图，再存本地私有目录。 */
    private val avatarPicker: ActivityResultLauncher<PickVisualMediaRequest> =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        cropLauncher.launch(AvatarCropActivity.intent(this, uri))
    }

    /** 裁剪页确认后落库；「重新选择」则重新打开相册。 */
    private val cropLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        when (result.resultCode) {
            RESULT_OK -> {
                val path = AvatarCropActivity.cropPathFrom(result.data) ?: run {
                    Toast.makeText(this, "裁剪结果读取失败，请重试", Toast.LENGTH_SHORT).show()
                    return@registerForActivityResult
                }
                val appContext = applicationContext
                lifecycleScope.launch {
                    val saved = withContext(Dispatchers.IO) { UserAvatarStore.saveCropped(appContext, path) }
                    renderAvatar()
                    if (!saved) {
                        Toast.makeText(appContext, "这张图片保存失败，换一张试试", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            AvatarCropActivity.RESULT_REPICK -> {
                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
    }

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPermission = granted
        binding.permissionWarning.isVisible = !granted
        if (granted) vm.setProactive(true)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 导航栏区域用 root 底色填充，内容在上方
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)
        // 设置是首页的二级页，返回 = 关掉这一页
        binding.btnBack.setOnClickListener { finish() }
        hasNotifPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

        // 「我的信息」：昵称 + 性别都存 SharedPreferences，注入 prompt 时读它们
        fillUserNickname()
        fillUserGender()

        binding.rowShare.setOnClickListener {
            startActivity(com.rabbitc.aicompanion.ui.share.ShareActivity.intent(this))
        }
        // 本机模型入口已经挪进「AI 服务」页：它和「用哪个模型」是同一件事
        binding.rowDataCenter.setOnClickListener {
            startActivity(DataCenterActivity.intent(this))
        }
        binding.rowAbout.setOnClickListener {
            startActivity(com.rabbitc.aicompanion.ui.about.AboutActivity.intent(this))
        }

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

        // 群聊离线推进：默认关闭，打开时把「会在后台消耗额度」说清楚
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

        binding.avatarRow.setOnClickListener {
            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnResetAvatar.setOnClickListener {
            UserAvatarStore.reset(this)
            renderAvatar()
        }

        binding.aboutSubtitle.text = "陪伴Ta v${BuildConfig.VERSION_NAME} 作者与故事"
        binding.updateStatus.text = "当前版本 v${BuildConfig.VERSION_NAME}"
        binding.updateAutoSwitch.isChecked = UpdateChecker.isEnabled(this)
        binding.updateAutoSwitch.setOnCheckedChangeListener { _, checked ->
            UpdateChecker.setEnabled(this, checked)
            binding.btnCheckUpdate.isEnabled = checked
            if (!checked) binding.updateStatus.text = "自动检查已关闭，只能手动检查"
        }
        binding.btnCheckUpdate.isEnabled = UpdateChecker.isEnabled(this)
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
        val ctx = this
        checkingUpdate = true
        binding.btnCheckUpdate.isEnabled = false
        binding.updateStatus.text = "正在检查…"
        lifecycleScope.launch {
            val result = UpdateChecker.check(ctx)
            UpdateChecker.markChecked(ctx)
            checkingUpdate = false
            binding.btnCheckUpdate.isEnabled = UpdateChecker.isEnabled(ctx)
            when (result) {
                is UpdateChecker.Result.Newer -> {
                    binding.updateStatus.text = "发现新版本 ${result.version}"
                    UpdateChecker.showDialog(ctx, result)
                }
                is UpdateChecker.Result.Latest -> binding.updateStatus.text = "已是最新版本 v${result.version}"
                UpdateChecker.Result.NoRelease -> binding.updateStatus.text = "还没有发布过发行版"
                is UpdateChecker.Result.Failed -> binding.updateStatus.text = "检查失败：${result.reason}"
            }
            if (manual) Toast.makeText(ctx, binding.updateStatus.text, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 昵称：角色叫我的方式。边打边存（[android.widget.EditText] 的输入监听），不设「保存」按钮。
     *
     * 为什么不用 TextWatcher 之外的机制：这个值只进 prompt 的可变区，下一句话就会带上，
     * 用户不需要再点一次确认；写 prefs 用 apply()，不会卡输入。
     */
    private fun fillUserNickname() {
        val input = binding.userNickname
        // 先用 setText 会让 TextWatcher 立刻把「读到的值」再写回去，这里先挂监听前赋值
        input.setText(UserPrefs.nickname(this))
        input.doAfterTextChanged { editable ->
            val raw = editable?.toString().orEmpty()
            // 只存清洗后的值，但**不回写输入框**——否则用户打空格时会被光标拽回去
            UserPrefs.setNickname(this, raw)
        }
        input.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                // 失焦时把清洗结果同步回输入框（去掉多余空格、截断超长）
                val clean = UserPrefs.sanitize(input.text.toString())
                if (clean != input.text.toString()) input.setText(clean)
            }
        }
    }

    /**
     * 我的性别：男 / 女 / 自定义 / 秘密，默认「秘密」。
     *
     * 存在 `local_ui` 这一组偏好里（和用户头像同一个 prefs），不跟任何角色的关系绑定——
     * 它描述的是「我」，不是某段关系。四颗芯片的行为交给 [GenderPicker]。
     */
    private fun fillUserGender() {
        val prefs = getSharedPreferences(UserPrefs.PREFS, MODE_PRIVATE)
        GenderPicker.bind(
            activity = this,
            group = binding.userGenderGroup,
            current = prefs.getString(UserPrefs.KEY_GENDER, null),
            makeChip = { label ->
                // 和角色编辑页的性别标签同一套 chip_qq 样式（QqChip + selector 背景/文字色）
                (layoutInflater.inflate(R.layout.chip_qq, binding.userGenderGroup, false) as Chip)
                    .apply {
                        id = View.generateViewId()
                        text = label
                    }
            },
            onPicked = { value ->
                prefs.edit().putString(UserPrefs.KEY_GENDER, value).apply()
            },
        )
    }

    /**
     * 这两个开关都会在后台调用模型，用户看不到调用过程，但 Token 照扣。
     * 开启前必须明确告知；取消时把开关退回关闭，避免「视觉上开了、实际没开」。
     */
    private fun warnTokenUsage(
        title: String,
        message: String,
        onConfirm: () -> Unit,
        onCancel: () -> Unit,
    ) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("仍要开启") { _, _ -> onConfirm() }
            .setNegativeButton("取消") { _, _ -> onCancel() }
            .show()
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
        val ctx = this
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
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("确认清除？")
            .setMessage("将删除所有角色、会话、消息、记忆、画像、附件与 AI 服务配置，且无法通过应用界面恢复。")
            .setPositiveButton("彻底清除") { _, _ ->
                vm.clearAll {
                    UserAvatarStore.clear(this)
                    renderAvatar()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
