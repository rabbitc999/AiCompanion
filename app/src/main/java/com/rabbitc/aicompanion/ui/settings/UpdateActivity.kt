package com.rabbitc.aicompanion.ui.settings

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.update.UpdateChecker
import com.rabbitc.aicompanion.databinding.ActivityUpdateBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/** 更新独立设置页：版本状态、手动检查、自动检查。 */
class UpdateActivity : AppCompatActivity() {

    private lateinit var binding: ActivityUpdateBinding
    private var checkingUpdate = false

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
        binding = ActivityUpdateBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        binding.updateStatus.text = "当前版本 v${BuildConfig.VERSION_NAME}"
        binding.updateAutoSwitch.isChecked = UpdateChecker.isEnabled(this)
        binding.updateAutoSwitch.setOnCheckedChangeListener { _, checked ->
            UpdateChecker.setEnabled(this, checked)
            binding.btnCheckUpdate.isEnabled = checked
            if (!checked) binding.updateStatus.text = "自动检查已关闭，只能手动检查"
        }
        binding.btnCheckUpdate.isEnabled = UpdateChecker.isEnabled(this)
        binding.btnCheckUpdate.setOnClickListener { checkUpdate(manual = true) }
    }

    /**
     * 检查更新。
     *
     * @param manual manual
     */
    private fun checkUpdate(manual: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        binding.btnCheckUpdate.isEnabled = false
        binding.updateStatus.text = "正在检查…"
        lifecycleScope.launch {
            val result = UpdateChecker.check(this@UpdateActivity)
            UpdateChecker.markChecked(this@UpdateActivity)
            checkingUpdate = false
            binding.btnCheckUpdate.isEnabled = UpdateChecker.isEnabled(this@UpdateActivity)
            when (result) {
                is UpdateChecker.Result.Newer -> {
                    binding.updateStatus.text = "发现新版本 ${result.version}"
                    UpdateChecker.showDialog(this@UpdateActivity, result)
                }
                is UpdateChecker.Result.Latest -> binding.updateStatus.text = "已是最新版本 v${result.version}"
                UpdateChecker.Result.NoRelease -> binding.updateStatus.text = "还没有发布过发行版"
                is UpdateChecker.Result.Failed -> binding.updateStatus.text = "检查失败：${result.reason}"
            }
            if (manual) Toast.makeText(this@UpdateActivity, binding.updateStatus.text, Toast.LENGTH_SHORT).show()
        }
    }
}
