package com.rabbitc.aicompanion.ui.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.voice.VoiceSettings
import com.rabbitc.aicompanion.databinding.ActivityVoiceCallSettingsBinding
import com.rabbitc.aicompanion.ui.MetroInsets

/** 语音通话独立设置页：只切换系统引擎 / 服务商引擎，并说明计费口径。 */
class VoiceCallSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVoiceCallSettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityVoiceCallSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        binding.voiceProviderSwitch.isChecked = VoiceSettings.useProviderEngine(this)
        binding.voiceProviderSwitch.setOnCheckedChangeListener { _, checked ->
            VoiceSettings.setProviderEngine(this, checked)
            renderHint()
        }
        renderHint()
    }

    private fun renderHint() {
        binding.voiceEngineHint.text = if (VoiceSettings.useProviderEngine(this)) {
            "服务商引擎：识别与合成走 DeepSeek 官方接口，按量计费，通话前会提示费用；不支持语音的服务商不会显示通话入口。"
        } else {
            "系统引擎：用手机自带的语音识别与合成，不调用服务商语音接口、不额外计费；通话前不再弹费用提示。"
        }
    }
}
