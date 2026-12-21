package com.rabbitc.aicompanion.core.voice

import android.content.Context

/**
 * 语音播报开关。TTS 默认关闭：用户不点聊天页的声音图标，AI 永远不会出声。
 *
 * 播报一律用系统合成（[SystemSpeechOutput]），不再有「服务商引擎」这一档，
 * 所以这里只剩一个布尔值。
 */
object VoiceSettings {

    private const val PREFS = "voice"
    private const val KEY_TTS = "tts_enabled"
    private const val DEFAULT_TTS = false

    /**
     * 是否启用语音播报。
     * @param context 上下文
     */
    fun isTtsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_TTS, DEFAULT_TTS)

    /**
     * 设置语音播报开关。
     * @param context 上下文
     * @param enabled 是否启用
     */
    fun setTtsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_TTS, enabled).apply()
    }
}
