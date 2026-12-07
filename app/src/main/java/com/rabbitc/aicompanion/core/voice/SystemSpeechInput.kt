package com.rabbitc.aicompanion.core.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 系统语音识别：不调用服务商接口，也不产生语音服务费。 */
class SystemSpeechInput(context: Context) : SpeechInput {

    private val appContext = context.applicationContext
    private var textCallback: (String) -> Unit = {}
    private var stateCallback: (String) -> Unit = {}
    private var speechStartCallback: () -> Unit = {}
    private val recognizer: SpeechRecognizer? = SpeechRecognizer.createSpeechRecognizer(appContext)
    private val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }

    @Volatile
    override var isListening: Boolean = false
        private set

    override val available: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    init {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                stateCallback("我在听…")
            }

            override fun onBeginningOfSpeech() {
                speechStartCallback()
                stateCallback("听到了，你说…")
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                isListening = false
                stateCallback("听完了，我想想…")
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orBlank()
                if (text.isNotBlank()) textCallback(text) else stateCallback("没听清，再说一次？")
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onError(error: Int) {
                isListening = false
                stateCallback(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "没听清，再说一次？"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没听到声音，点麦克风再说"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "需要麦克风权限"
                        else -> "系统识别失败，可以改用文字输入"
                    },
                )
            }
        })
    }

    override suspend fun start(
        onText: (String) -> Unit,
        onState: (String) -> Unit,
        onSpeechStart: () -> Unit,
    ): Boolean = withContext(Dispatchers.Main) {
        textCallback = onText
        stateCallback = onState
        speechStartCallback = onSpeechStart
        if (recognizer == null || !available || isListening) return@withContext false
        runCatching { recognizer.startListening(intent) }
            .onFailure { stateCallback("系统识别启动失败") }
        true
    }

    override fun stop() {
        if (!isListening) return
        runCatching { recognizer?.stopListening() }
        isListening = false
    }

    override fun destroy() {
        runCatching { recognizer?.destroy() }
        isListening = false
    }

    private fun String?.orBlank(): String = this?.trim().orEmpty()
}
