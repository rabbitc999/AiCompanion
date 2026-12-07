package com.rabbitc.aicompanion.ui.chat

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.voice.CameraTrigger
import com.rabbitc.aicompanion.core.voice.ProviderSpeechInput
import com.rabbitc.aicompanion.core.voice.SpeechInput
import com.rabbitc.aicompanion.core.voice.SpeechOutput
import com.rabbitc.aicompanion.core.voice.SystemSpeechInput
import com.rabbitc.aicompanion.core.voice.SystemSpeechOutput
import com.rabbitc.aicompanion.core.voice.VoiceSettings
import com.rabbitc.aicompanion.core.voice.WavSpeechOutput
import com.rabbitc.aicompanion.databinding.ActivityCallBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch
import java.io.File

/**
 * 语音通话页：一问一答。
 *
 * 用户开口会打断 AI 播报；说「你帮我看看」才拍照发给 AI。
 * 语音引擎由设置页选择：系统引擎免费，服务商引擎走 DeepSeek ASR/TTS 并按量计费。
 */
class CallActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCallBinding
    private val companionId by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val vm: ChatViewModel by lazy {
        ViewModelProvider(this, ChatViewModel.factory(this, companionId))[ChatViewModel::class.java]
    }

    private val startedAt = System.currentTimeMillis()
    private var turns = 0
    private var photoCount = 0
    private var pendingPhotoText = ""
    private var micOn = false
    private var speakerOn = false
    private var saving = false
    private var lastAssistantId = 0L
    private var firstMessages = true
    private var wasGenerating = false
    private val seenMessageIds = mutableSetOf<Long>()
    private val callTranscript = StringBuilder()

    private var speechInput: SpeechInput? = null
    private var speechOutput: SpeechOutput? = null
    private var photoUri: Uri? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) setMic(true) else {
            micOn = false
            Toast.makeText(this, "需要麦克风权限才能通话", Toast.LENGTH_SHORT).show()
        }
    }

    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && photoUri != null) {
            photoCount++
            vm.sendPhoto(this, photoUri!!, pendingPhotoText)
            pendingPhotoText = ""
            setStatus("拍好了，我看看…")
        } else {
            pendingPhotoText = ""
            setStatus("没拍到，再试一次")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityCallBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { hangup() }
        binding.btnHangup.setOnClickListener { hangup() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = hangup()
        })
        binding.btnHistory.setOnClickListener {
            startActivity(CallHistoryActivity.intent(this, companionId))
        }
        binding.btnMic.setOnClickListener { setMic(!micOn) }
        binding.btnSpeaker.setOnClickListener {
            speakerOn = !speakerOn
            VoiceSettings.setTtsEnabled(this, speakerOn)
            renderSpeaker()
            if (!speakerOn) speechOutput?.stop()
            setStatus(if (speakerOn) "语音播报已开启" else "语音播报已关闭")
        }
        binding.btnCamera.setOnClickListener {
            if (pendingPhotoText.isBlank()) {
                Toast.makeText(this, "先说一句「你帮我看看」，我再拍照", Toast.LENGTH_SHORT).show()
            } else {
                openCamera()
            }
        }
        binding.btnSendText.setOnClickListener {
            val text = binding.callInput.text?.toString().orEmpty()
            binding.callInput.setText("")
            submitText(text)
        }

        speakerOn = VoiceSettings.isTtsEnabled(this)
        renderSpeaker()
        observe()

        lifecycleScope.launch {
            val providerEngine = VoiceSettings.useProviderEngine(this@CallActivity)
            if (!vm.supportsVoiceCall(providerEngine)) {
                Toast.makeText(this@CallActivity, "当前语音引擎不支持AI语音识别，通话未开启", Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            initVoiceEngines(providerEngine)
            if (speechInput?.available != true) {
                Toast.makeText(this@CallActivity, "这台设备没有可用的语音识别服务", Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            setMic(true)
        }
    }

    private fun initVoiceEngines(providerEngine: Boolean) {
        if (providerEngine) {
            speechInput = ProviderSpeechInput(this) { file -> vm.transcribeCall(file) }
            speechOutput = WavSpeechOutput(this) { text, out -> vm.synthesizeCall(text, out) }
        } else {
            speechInput = SystemSpeechInput(this)
            speechOutput = SystemSpeechOutput(this)
        }
    }

    private fun observe() {
        lifecycleScope.launch {
            vm.activeCompanion.collect { c ->
                binding.callTitle.text = "${c?.name ?: "Ta"} · 语音通话"
            }
        }
        lifecycleScope.launch {
            vm.messages.collect { list ->
                val visible = list.filter { it.content.isNotBlank() && it.role != "system" }
                binding.transcriptText.text = visible.takeLast(10).joinToString("\n") {
                    "${if (it.role == "user") "我" else "Ta"}：${it.content}"
                }
                val newest = visible.filter { it.role == "assistant" }.maxOfOrNull { it.id } ?: 0L
                if (firstMessages) {
                    // 进通话前的历史不算这次通话，别回放、也别存进记录
                    seenMessageIds.addAll(visible.map { it.id })
                    lastAssistantId = newest
                    firstMessages = false
                } else {
                    val fresh = visible.filterNot { it.id in seenMessageIds }
                    fresh.forEach { msg ->
                        seenMessageIds += msg.id
                        callTranscript.append(
                            "${if (msg.role == "user") "我" else "Ta"}：${msg.content}\n",
                        )
                    }
                    val freshAssistant = fresh.filter { it.role == "assistant" }
                    if (freshAssistant.isNotEmpty()) {
                        lastAssistantId = maxOf(lastAssistantId, newest)
                        if (speakerOn) speak(freshAssistant.joinToString(" ") { it.content })
                    }
                }
            }
        }
        lifecycleScope.launch {
            vm.generation.collect { state ->
                if (state.error.isNotBlank()) setStatus(state.error)
                if (state.generating) {
                    wasGenerating = true
                } else if (wasGenerating) {
                    wasGenerating = false
                    // 播报开着时由 TTS 的 onDone 负责重启；关着时这里补上，仍能继续下一句
                    if (micOn && speechOutput?.isSpeaking != true) startListening()
                }
            }
        }
    }

    private fun speak(text: String) {
        if (text.isBlank()) return
        lifecycleScope.launch {
            speechOutput?.speak(text) {
                setStatus("我在听…")
                if (micOn) startListening()
            }
        }
    }

    /** 用户一开口就停掉播报——一问一答，不跟 AI 抢话。 */
    private fun interruptSpeech() {
        if (speechOutput?.isSpeaking == true) {
            speechOutput?.stop()
            setStatus("你先说，我听着…")
        }
    }

    private fun onRecognized(text: String) = submitText(text)

    private fun submitText(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        if (vm.generation.value.generating) {
            setStatus("等我说完这一句…")
            return
        }
        turns++
        if (CameraTrigger.matches(clean)) {
            pendingPhotoText = clean
            setStatus("你等我拍张照…")
            openCamera()
            return
        }
        vm.send(clean)
        setStatus("我想想…")
    }

    private fun setMic(enabled: Boolean) {
        micOn = enabled
        binding.btnMic.setImageResource(if (enabled) R.drawable.ic_mic else R.drawable.ic_mic_off)
        if (!enabled) {
            speechInput?.stop()
            setStatus("麦克风已关闭")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startListening()
    }

    private fun startListening() {
        val input = speechInput ?: return
        if (!micOn || input.isListening) return
        lifecycleScope.launch {
            input.start(::onRecognized, ::setStatus, ::interruptSpeech)
        }
    }

    private fun renderSpeaker() {
        binding.btnSpeaker.setImageResource(if (speakerOn) R.drawable.ic_speaker_on else R.drawable.ic_speaker_off)
        binding.btnSpeaker.alpha = if (speakerOn) 1f else 0.55f
    }

    private fun setStatus(text: String) {
        binding.statusText.text = text
    }

    private fun openCamera() {
        val dir = File(filesDir, "call_photos").apply { mkdirs() }
        val file = File(dir, "look_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        photoUri = uri
        cameraLauncher.launch(uri)
    }

    private fun hangup() {
        if (saving) return
        saving = true
        micOn = false
        speechInput?.stop()
        speechOutput?.stop()
        setStatus("通话结束")
        val transcript = callTranscript.toString().ifBlank { binding.transcriptText.text.toString() }
        lifecycleScope.launch {
            vm.saveCallSession(startedAt, transcript, turns, photoCount)
            finish()
        }
    }

    override fun onDestroy() {
        speechInput?.destroy()
        speechOutput?.destroy()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"

        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, CallActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
