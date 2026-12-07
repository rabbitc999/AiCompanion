package com.rabbitc.aicompanion.core.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * 语音播报接口。聊天页的声音图标只控制「要不要调用它」，默认关闭。
 *
 * 只有系统合成这一种实现：不调用任何服务商语音接口，也不产生语音服务费。
 * 以前还有一版「服务商 TTS（合成 WAV 再播放）」，随语音通话一起删除了。
 */
interface SpeechOutput {
    val isSpeaking: Boolean
    suspend fun speak(text: String, onDone: () -> Unit)
    fun stop()
    fun destroy()
}

/** 系统合成：不花钱；缺中文数据时退回系统默认语言。 */
class SystemSpeechOutput(context: Context) : SpeechOutput, TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pending: Pair<String, () -> Unit>? = null
    private var done: (() -> Unit)? = null
    private var destroyed = false

    override val isSpeaking: Boolean get() = tts?.isSpeaking == true

    override fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            ready = false
            return
        }
        val result = engine.setLanguage(Locale.CHINESE)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.getDefault())
        }
        engine.setSpeechRate(1.0f)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                val cb = done
                done = null
                cb?.invoke()
            }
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

    override suspend fun speak(text: String, onDone: () -> Unit) {
        if (destroyed || text.isBlank()) {
            onDone()
            return
        }
        if (tts == null || !ready) {
            pending = text to onDone
            return
        }
        speakNow(text, onDone)
    }

    private fun speakNow(text: String, onDone: () -> Unit) {
        done = onDone
        tts?.speak(text.trim(), TextToSpeech.QUEUE_FLUSH, null, "companion_tts")
    }

    override fun stop() {
        pending = null
        val cb = done
        done = null
        tts?.stop()
        cb?.invoke()
    }

    override fun destroy() {
        destroyed = true
        pending = null
        done = null
        tts?.shutdown()
        tts = null
    }
}
