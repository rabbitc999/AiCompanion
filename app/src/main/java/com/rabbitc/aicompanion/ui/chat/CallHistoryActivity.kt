package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CallSessionEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.voice.CallCards
import com.rabbitc.aicompanion.databinding.ActivityCallHistoryBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

/** 通话记录回看页：点聊天里的电话气泡进来，只看文字，不重放音频。 */
class CallHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCallHistoryBinding
    private lateinit var db: AppDatabase
    private val companionId by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private var selectedId: Long = 0L
    private var sessions: List<CallSessionEntity> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityCallHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }
        db = AppDatabase.get(this)
        selectedId = intent.getLongExtra(EXTRA_CALL_ID, 0L)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.callSessionDao().observeFor(companionId).collect { list ->
                    sessions = list
                    if (selectedId == 0L) selectedId = list.firstOrNull()?.id ?: 0L
                    render()
                }
            }
        }
    }

    private fun render() {
        val session = sessions.firstOrNull { it.id == selectedId }
        binding.sessionMeta.isVisible = session != null
        binding.sessionTranscript.isVisible = session != null
        if (session == null) {
            binding.sessionTranscript.text = "还没有通话记录。"
            return
        }
        val fmt = SimpleDateFormat("MM月dd日 HH:mm", Locale.getDefault())
        binding.sessionMeta.text = "${fmt.format(session.startedAt)} · " +
            "${CallCards.duration(((session.endedAt - session.startedAt) / 1000).toInt())} · " +
            "${session.turns} 轮 · 拍照 ${session.photoCount} 次"
        binding.sessionTranscript.text = session.transcript.ifBlank { "这次通话没有文字内容。" }

        binding.sessionList.removeAllViews()
        sessions.forEach { item ->
            val row = TextView(this, null, 0, R.style.QqBody).apply {
                text = "${fmt.format(item.startedAt)} · ${item.turns} 轮"
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 24, 0, 24)
                setOnClickListener {
                    selectedId = item.id
                    render()
                }
            }
            binding.sessionList.addView(row)
        }
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
        private const val EXTRA_CALL_ID = "callId"

        fun intent(context: Context, companionId: Long, callId: Long = 0L): Intent =
            Intent(context, CallHistoryActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
                .putExtra(EXTRA_CALL_ID, callId)
    }
}
