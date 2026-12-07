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
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.location.LocationRepository
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.core.weather.WeatherRepository
import com.rabbitc.aicompanion.databinding.ActivitySettingsBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarCropActivity
import com.rabbitc.aicompanion.ui.avatar.GenderPicker
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import com.rabbitc.aicompanion.ui.data.DataCenterActivity
import com.rabbitc.aicompanion.ui.group.DebugGroupFixture
import com.rabbitc.aicompanion.ui.group.GroupTrialActivity
import com.rabbitc.aicompanion.ui.provider.ProvidersActivity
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

    /** 程序化改开关状态时吞掉回调，别把「位置关了 → 天气自动关」再写一遍。 */
    private var syncingWeatherSwitch = false

    private val vm: SettingsViewModel by viewModels { SettingsViewModel.factory(this) }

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

    private val locationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            LocationRepository.setEnabled(this, true)
            renderWeather()
            refreshLocation()
        } else {
            LocationRepository.setEnabled(this, false)
            WeatherRepository.setEnabled(this, false)
            binding.locationSwitch.isChecked = false
            Toast.makeText(this, "没有定位权限，已保持关闭", Toast.LENGTH_SHORT).show()
        }
        renderLocationHint()
        renderWeather()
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
        // 「我的信息」：昵称 + 性别都存 SharedPreferences，注入 prompt 时读它们
        fillUserNickname()
        fillUserGender()

        binding.locationSwitch.isChecked = LocationRepository.isEnabled(this)
        binding.locationSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    LocationRepository.setEnabled(this, true)
                    refreshLocation()
                } else {
                    locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                }
            } else {
                LocationRepository.setEnabled(this, false)
                WeatherRepository.setEnabled(this, false)
                renderLocationHint()
                renderWeather()
            }
        }
        renderLocationHint()
        if (LocationRepository.isEnabled(this)) refreshLocation()

        // 天气：依赖位置里的城市中心；程序化改状态时用 syncingWeatherSwitch 吞掉回调
        binding.weatherSwitch.isChecked = WeatherRepository.isEnabled(this)
        binding.weatherSwitch.setOnCheckedChangeListener { _, checked ->
            if (syncingWeatherSwitch) return@setOnCheckedChangeListener
            if (checked && !LocationRepository.isEnabled(this)) {
                syncingWeatherSwitch = true
                binding.weatherSwitch.isChecked = false
                syncingWeatherSwitch = false
                Toast.makeText(this, "先开启上面的位置开关", Toast.LENGTH_SHORT).show()
                renderWeather()
                return@setOnCheckedChangeListener
            }
            WeatherRepository.setEnabled(this, checked)
            if (checked) {
                lifecycleScope.launch {
                    binding.weatherHint.text = "正在获取天气…"
                    WeatherRepository.refresh(this@SettingsActivity, force = true)
                    renderWeatherHint()
                }
            } else {
                renderWeatherHint()
            }
        }
        renderWeather()

        binding.rowAiService.setOnClickListener {
            startActivity(Intent(this, ProvidersActivity::class.java))
        }
        binding.rowThemeStyle.setOnClickListener {
            startActivity(Intent(this, ThemeStyleActivity::class.java))
        }
        binding.rowProactive.setOnClickListener {
            startActivity(Intent(this, ProactiveSettingsActivity::class.java))
        }
        binding.rowUpdate.setOnClickListener {
            startActivity(Intent(this, UpdateActivity::class.java))
        }
        binding.updateSummary.text = "当前版本 v${BuildConfig.VERSION_NAME} · 检查与自动更新"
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

        binding.avatarRow.setOnClickListener {
            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnResetAvatar.setOnClickListener {
            UserAvatarStore.reset(this)
            renderAvatar()
        }

        binding.aboutSubtitle.text = "陪伴Ta v${BuildConfig.VERSION_NAME} 作者与故事"
        renderAvatar()
    }

    /**
     * 昵称：角色叫我的方式。边打边存（[android.widget.EditText] 的输入监听），不设「保存」按钮。
     *
     * 为什么不用 TextWatcher 之外的机制：这个值只进 prompt 的可变区，下一句话就会带上，
     * 用户不需要再点一次确认；写 prefs 用 apply()，不会卡输入。
     */
    private fun refreshLocation() {
        lifecycleScope.launch {
            binding.locationHint.text = "正在定位…"
            LocationRepository.refresh(this@SettingsActivity)
            renderLocationHint()
            renderWeather()
            // 天气要等位置缓存里有城市中心再拉；拿不到就保持「正在获取 / 稍后重试」的提示
            if (WeatherRepository.isEnabled(this@SettingsActivity)) {
                WeatherRepository.refresh(this@SettingsActivity)
                renderWeatherHint()
            }
        }
    }

    /** 位置关掉时天气也一起关：没有城市就查不了天气，留个开着但永远没数据的开关只会误导。 */
    private fun renderWeather() {
        val locationOn = LocationRepository.isEnabled(this)
        binding.weatherSwitch.isEnabled = locationOn
        if (!locationOn && binding.weatherSwitch.isChecked) {
            syncingWeatherSwitch = true
            binding.weatherSwitch.isChecked = false
            syncingWeatherSwitch = false
            WeatherRepository.setEnabled(this, false)
        }
        renderWeatherHint()
    }

    private fun renderWeatherHint() {
        binding.weatherHint.text = WeatherRepository.hint(this)
    }

    private fun renderLocationHint() {
        binding.locationHint.text = LocationRepository.hint(this)
    }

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
}
