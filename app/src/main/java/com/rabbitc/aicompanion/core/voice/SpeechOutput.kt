package com.rabbitc.aicompanion.core.voice

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale

/** TTS 播报接口。聊天页的声音图标只控制「要不要调用它」，默认关闭。 */
interface SpeechOutput {
    val isSpeaking: Boolean
    suspend fun speak(text: String, onDone: () -> Unit)
    fun stop()
    fun destroy()
}

/** 服务商引擎：先把文字合成 WAV，再播放；用户一开口就 stop()，立即打断。 */
class WavSpeechOutput(
    context: Context,
    private val synthesize: suspend (String, File) -> Result<File>,
) : SpeechOutput {

    private val appContext = context.applicationContext
    private var player: MediaPlayer? = null
    private var done: (() -> Unit)? = null
    private var destroyed = false

    override val isSpeaking: Boolean get() = player?.isPlaying == true

    override suspend fun speak(text: String, onDone: () -> Unit) {
        if (destroyed || text.isBlank()) {
            onDone()
            return
        }
        val file = File(appContext.cacheDir, "call_tts_${System.currentTimeMillis()}.wav")
        val result = synthesize(text, file)
        if (destroyed) return
        val wav = result.getOrNull()
        if (wav == null || !wav.exists()) {
            onDone()
            return
        }
        play(wav, onDone)
    }

    private fun play(file: File, onDone: () -> Unit) {
        stop()
        val mp = MediaPlayer()
        player = mp
        done = onDone
        runCatching {
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            mp.setOnCompletionListener {
                clear(mp)
                onDone()
                file.delete()
            }
            mp.setOnErrorListener { _, _, _ ->
                clear(mp)
                onDone()
                file.delete()
                true
            }
            mp.start()
        }.onFailure {
            clear(mp)
            onDone()
            file.delete()
        }
    }

    override fun stop() {
        val mp = player ?: return
        val callback = done
        clear(mp)
        done = null
        callback?.invoke()
    }

    override fun destroy() {
        destroyed = true
        val mp = player
        done = null
        if (mp != null) clear(mp)
    }

    private fun clear(mp: MediaPlayer) {
        runCatching {
            if (mp.isPlaying) mp.stop()
            mp.reset()
            mp.release()
        }
        if (player === mp) player = null
    }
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
        tts?.speak(text.trim(), TextToSpeech.QUEUE_FLUSH, null, "companion_call_tts")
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
