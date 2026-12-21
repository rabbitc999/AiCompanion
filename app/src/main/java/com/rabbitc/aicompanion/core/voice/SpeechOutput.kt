package com.rabbitc.aicompanion.core.voice

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * 语音播报接口。聊天页的声音图标只控制「要不要调用它」，默认关闭。
 *
 * 只有系统合成这一种实现：不调用任何服务商语音接口，也不产生语音服务费。
 */
interface SpeechOutput {
    val isSpeaking: Boolean
    /**
     * 播报文本。
     * @param text 文本
     * @param onDone 输入参数 onDone
     */
    suspend fun speak(text: String, onDone: () -> Unit)
    /** 停止播放。 */
    fun stop()
    /** 释放资源。 */
    fun destroy()
}

/**
 * 系统合成：不花钱；缺中文数据时退回系统默认语言。
 *
 * 两个坑都踩过：
 * 1. 有的机器 `tts_default_synth` 是空的，走「默认引擎」必然绑不上，
 *    日志是 `TextToSpeech: stop failed: not bound to TTS engine`，一句都念不出来。
 *    所以默认引擎失败后会显式挑一个已安装的 TTS 服务重试一次（[firstEngineName]）。
 * 2. 引擎起来了但没中文语音包。这两种情况都要 [onUnavailable] 说一声，
 *    以前是静默 return，用户点了声音图标什么都不会发生。
 */
class SystemSpeechOutput(
    context: Context,
    private val onUnavailable: (String) -> Unit = {},
) : SpeechOutput, TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var retriedWithExplicitEngine = false
    private var ready = false
    private var failed = false
    private var notified = false
    private var pending: Pair<String, () -> Unit>? = null
    private var done: (() -> Unit)? = null
    private var destroyed = false

    init {
        tts = TextToSpeech(appContext, this)
    }

    override val isSpeaking: Boolean get() = tts?.isSpeaking == true

    /**
     * 初始化回调。
     * @param status 输入参数 status
     */
    override fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            // 没有默认引擎时换一个显式引擎再试一次，别直接放弃
            if (bindExplicitEngine()) return
            fail("系统语音合成启动失败：请在系统设置里启用「文字转语音」引擎")
            return
        }
        val result = engine.setLanguage(Locale.CHINESE)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            val fallback = engine.setLanguage(Locale.getDefault())
            if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) {
                fail("系统缺少中文语音数据：请在系统设置里下载语音包")
                return
            }
        }
        engine.setSpeechRate(1.0f)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            /**
             * 开始回调。
             * @param utteranceId 输入参数 utteranceId
             */
            override fun onStart(utteranceId: String?) = Unit
            /**
             * 完成回调。
             * @param utteranceId 输入参数 utteranceId
             */
            override fun onDone(utteranceId: String?) {
                val cb = done
                done = null
                cb?.invoke()
            }
            /**
             * 错误回调。
             * @param utteranceId 输入参数 utteranceId
             */
            override fun onError(utteranceId: String?) {
                val cb = done
                done = null
                cb?.invoke()
            }
        })
        ready = true
        pending?.let { (text, cb) ->
            pending = null
            speakNow(text, cb)
        }
    }

    /** 引擎不可用：清掉待播、只通知一次、把回调放掉，别让调用方一直等。 */
    private fun fail(message: String) {
        ready = false
        failed = true
        val cb = pending?.second
        pending = null
        if (!notified) {
            notified = true
            onUnavailable(message)
        }
        cb?.invoke()
    }

    /**
     * 用第一个已安装的 TTS 服务重建引擎。
     *
     * `tts_default_synth` 为空时 `TextToSpeech(context, listener)` 绑不上任何东西，
     * 这时必须把引擎包名显式传进去。只重试一次，避免来回打转。
     */
    private fun bindExplicitEngine(): Boolean {
        if (retriedWithExplicitEngine) return false
        retriedWithExplicitEngine = true
        val name = firstEngineName() ?: return false
        runCatching { tts?.shutdown() }
        tts = TextToSpeech(appContext, this, name)
        return true
    }

    /** 注意：Android 11+ 需要清单里的 `<queries>` 声明 TTS_SERVICE，否则这里查不到。 */
    private fun firstEngineName(): String? = runCatching {
        appContext.packageManager
            .queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            .mapNotNull { it.serviceInfo?.packageName }
            .firstOrNull()
    }.getOrNull()

    /**
     * 播报文本。
     * @param text 文本
     * @param onDone 输入参数 onDone
     */
    override suspend fun speak(text: String, onDone: () -> Unit) {
        if (destroyed || text.isBlank() || failed) {
            onDone()
            return
        }
        if (tts == null || !ready) {
            pending = text to onDone
            return
        }
        speakNow(text, onDone)
    }

    /**
     * 立即播报。
     * @param text 文本
     * @param onDone 输入参数 onDone
     */
    private fun speakNow(text: String, onDone: () -> Unit) {
        done = onDone
        tts?.speak(text.trim(), TextToSpeech.QUEUE_FLUSH, null, "companion_tts")
    }

    /** 停止播放。 */
    override fun stop() {
        pending = null
        val cb = done
        done = null
        tts?.stop()
        cb?.invoke()
    }

    /** 释放资源。 */
    override fun destroy() {
        destroyed = true
        pending = null
        done = null
        tts?.shutdown()
        tts = null
    }
}
