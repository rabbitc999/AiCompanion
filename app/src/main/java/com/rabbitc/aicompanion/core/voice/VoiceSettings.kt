package com.rabbitc.aicompanion.core.voice

import android.content.Context

/** 语音相关开关。TTS 默认关闭：用户不点聊天页的声音图标，AI 永远不会出声。 */
object VoiceSettings {

    private const val PREFS = "voice"
    private const val KEY_TTS = "tts_enabled"
    private const val DEFAULT_TTS = false
    private const val KEY_PROVIDER_ENGINE = "provider_voice_engine"
    private const val DEFAULT_PROVIDER_ENGINE = false

    fun isTtsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_TTS, DEFAULT_TTS)

    fun setTtsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_TTS, enabled).apply()
    }

    /** false = 系统识别 / 系统合成（免费）；true = 服务商 ASR / TTS（按量计费）。 */
    fun useProviderEngine(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PROVIDER_ENGINE, DEFAULT_PROVIDER_ENGINE)

    fun setProviderEngine(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PROVIDER_ENGINE, enabled).apply()
    }
}
