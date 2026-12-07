package com.rabbitc.aicompanion.core.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

/**
 * 通话语音输入接口。输入框不用它；只有通话页会创建。
 *
 * 两种实现共用这套回调：
 * - [SystemSpeechInput]：系统识别器，不花钱；
 * - [ProviderSpeechInput]：录音成 WAV 送服务商 ASR，按量计费。
 */
interface SpeechInput {
    val available: Boolean get() = true
    val isListening: Boolean
    suspend fun start(
        onText: (String) -> Unit,
        onState: (String) -> Unit,
        onSpeechStart: () -> Unit,
    ): Boolean
    fun stop()
    fun destroy()
}

/** 服务商引擎：16 kHz 单声道 WAV + 简单 VAD，用户开口即打断播报，静音后自动送去识别。 */
class ProviderSpeechInput(
    context: Context,
    private val transcribe: suspend (File) -> Result<String>,
) : SpeechInput {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var recorder: WavRecorder? = null
    private var cancelled = false

    @Volatile
    override var isListening: Boolean = false
        private set

    override suspend fun start(
        onText: (String) -> Unit,
        onState: (String) -> Unit,
        onSpeechStart: () -> Unit,
    ): Boolean {
        if (isListening) return false
        cancelled = false
        isListening = true
        val file = File(appContext.cacheDir, "call_asr_${System.currentTimeMillis()}.wav")
        val rec = WavRecorder()
        recorder = rec
        job = scope.launch {
            val ok = withContext(Dispatchers.IO) { rec.start(file) }
            if (!ok) {
                isListening = false
                onState("无法打开麦克风")
                return@launch
            }
            onState("我在听…")
            var speaking = false
            var lastVoice = System.currentTimeMillis()
            val started = System.currentTimeMillis()
            var levelJob: Job? = null
            levelJob = scope.launch {
                while (!cancelled && rec.isRecording) {
                    val peak = rec.lastPeak
                    if (peak > THRESHOLD) {
                        if (!speaking) {
                            speaking = true
                            onSpeechStart()
                        }
                        lastVoice = System.currentTimeMillis()
                    } else if (speaking && System.currentTimeMillis() - lastVoice > SILENCE_MS) {
                        break
                    }
                    if (System.currentTimeMillis() - started > MAX_MS) break
                    delay(50)
                }
                rec.stop()
            }
            levelJob?.join()
            val wav = rec.stop()
            isListening = false
            if (cancelled || wav == null || wav.length() <= 60) {
                onState("没听到声音")
                return@launch
            }
            onState("听完了，我识别一下…")
            val result = transcribe(wav)
            result.fold(
                onSuccess = { text ->
                    if (text.isNotBlank()) onText(text) else onState("没听清，再说一次？")
                },
                onFailure = { onState(it.message ?: "语音识别失败") },
            )
            wav.delete()
        }
        return true
    }

    override fun stop() {
        cancelled = true
        job?.cancel()
        job = null
        recorder?.stop()
        isListening = false
    }

    override fun destroy() {
        stop()
        scope.cancel()
    }

    private companion object {
        const val THRESHOLD = 900
        const val SILENCE_MS = 900L
        const val MAX_MS = 30_000L
    }
}

/** 只负责录 WAV 和给出峰值，不含业务逻辑。 */
private class WavRecorder {
    private var audio: AudioRecord? = null
    private var writing = false
    private var target: File? = null

    @Volatile
    var isRecording: Boolean = false
        private set

    @Volatile
    var lastPeak: Int = 0
        private set

    fun start(file: File): Boolean {
        val rate = 16_000
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(rate, channel, encoding)
        if (minBuf <= 0) return false
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.MIC, rate, channel, encoding, minBuf * 4) }
            .getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        target = file
        writing = true
        isRecording = true
        runCatching { writeHeader(file) }
        rec.startRecording()
        audio = rec
        val buffer = ShortArray(minBuf * 2)
        try {
            while (writing) {
                val read = rec.read(buffer, 0, buffer.size)
                if (read <= 0) break
                appendPcm(file, buffer, read)
                var peak = 0
                for (i in 0 until read) {
                    val v = abs(buffer[i].toInt())
                    if (v > peak) peak = v
                }
                lastPeak = peak
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
            audio = null
            isRecording = false
            runCatching { patchHeader(file) }
        }
        return true
    }

    fun stop(): File? {
        writing = false
        return target?.takeIf { it.exists() && it.length() > 44 }
    }

    private fun writeHeader(file: File) {
        RandomAccessFile(file, "rw").use { out ->
            out.setLength(0)
            out.write("RIFF".toByteArray(Charsets.US_ASCII))
            out.writeLE(0)
            out.write("WAVE".toByteArray(Charsets.US_ASCII))
            out.write("fmt ".toByteArray(Charsets.US_ASCII))
            out.writeLE(16)
            out.writeLE(1)
            out.writeLE(1)
            out.writeLE(16_000)
            out.writeLE(32_000)
            out.writeLE(2)
            out.writeLE(16)
            out.write("data".toByteArray(Charsets.US_ASCII))
            out.writeLE(0)
        }
    }

    private fun appendPcm(file: File, buffer: ShortArray, count: Int) {
        RandomAccessFile(file, "rw").use { out ->
            out.seek(out.length())
            for (i in 0 until count) out.writeLE(buffer[i].toInt() and 0xFFFF)
        }
    }

    private fun patchHeader(file: File) {
        val pcm = (file.length() - 44).coerceAtLeast(0).toInt()
        RandomAccessFile(file, "rw").use { out ->
            out.seek(4)
            out.writeLE(pcm + 36)
            out.seek(40)
            out.writeLE(pcm)
        }
    }

    private fun RandomAccessFile.writeLE(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }
}
