package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.group.GroupSummarizer
import com.rabbitc.aicompanion.core.summary.ChatSummarySettings
import com.rabbitc.aicompanion.core.summary.SingleChatSummarizer
import com.rabbitc.aicompanion.core.summary.SummaryEntropy
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityChatSummaryBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 聊天摘要页。
 *
 * 单聊：20 轮之外的旧对话压成 ≤1000 字摘要，超过 800 字会要求模型压缩；默认开启、每推荐 8 轮更新；可以在这里开关、看全文、手动压缩。
 * 群聊：摘要由群聊引擎每 10 轮滚动，这里只展示，不给开关（群聊上下文依赖它）。
 */
class ChatSummaryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatSummaryBinding
    private lateinit var db: AppDatabase

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    private val isGroup: Boolean by lazy { intent.getBooleanExtra(EXTRA_IS_GROUP, false) }

    private var conversation: ConversationEntity? = null
    private var companion: CompanionEntity? = null
    private var enabled = ChatSummarySettings.DEFAULT_ENABLED
    private var summary = ""
    private var compressing = false
    private var rewriting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityChatSummaryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.headTitle.text = if (isGroup) "群聊摘要" else "聊天摘要"

        binding.summarySwitch.setOnCheckedChangeListener { _, checked ->
            if (!isGroup && checked != enabled) setEnabled(checked)
        }
        binding.btnCompress.setOnClickListener { compressSummary() }
        binding.btnRewrite.setOnClickListener { rewriteSummary() }

        load()
        // AI 压缩 / 改写落库后，摘要和信息熵不用退出重进就能刷新
        if (conversationId > 0L) {
            lifecycleScope.launch {
                db.conversationDao().observeById(conversationId).collect { conv ->
                    if (conv != null) {
                        conversation = conv
                        summary = conv.summary.orEmpty()
                        render()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::db.isInitialized) load()
    }

    private fun load() {
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val conv = when {
                    conversationId > 0L -> db.conversationDao().getById(conversationId)
                    companionId > 0L -> db.conversationDao().getLatest(companionId)
                    else -> null
                }
                val comp = if (companionId > 0L) db.companionDao().getById(companionId) else null
                val on = db.appSettingsDao().getBool(
                    ChatSummarySettings.KEY_ENABLED, ChatSummarySettings.DEFAULT_ENABLED,
                )
                Snapshot(conv, comp, on)
            }
            conversation = snapshot.conversation
            companion = snapshot.companion
            enabled = snapshot.enabled
            summary = snapshot.conversation?.summary.orEmpty()
            render()
        }
    }

    private fun render() {
        binding.switchRow.isVisible = !isGroup
        binding.summarySwitch.setOnCheckedChangeListener(null)
        binding.summarySwitch.isChecked = enabled
        binding.summarySwitch.setOnCheckedChangeListener { _, checked ->
            if (!isGroup && checked != enabled) setEnabled(checked)
        }

        binding.title.text = if (isGroup) "群聊摘要" else "自动更新聊天摘要"
        binding.hint.text = when {
            isGroup -> "群聊摘要每 ${GroupSummarizer.CURSOR_STEP} 轮自动滚动一次，由群聊引擎维护。"
            !enabled -> "已关闭：不再更新摘要，也不会把它注入对话。"
            else -> "每 ${SingleChatSummarizer.RECOMMENDED_STEP} 轮更新一次；最近 20 轮保留原文，" +
                "更早的对话才进摘要。"
        }

        binding.summaryText.text = when {
            summary.isNotBlank() -> summary
            isGroup -> "群聊还没有摘要。聊满约 ${GroupSummarizer.CURSOR_STEP} 轮后会自动生成。"
            else -> "还没有摘要。聊满 20 轮后，再攒 " +
                "${SingleChatSummarizer.RECOMMENDED_STEP} 轮就会自动生成。"
        }
        binding.summaryText.alpha = if (summary.isBlank()) 0.6f else 1f
        if (summary.isNotBlank()) {
            binding.entropy.isVisible = true
            binding.entropy.text = SummaryEntropy.label(SummaryEntropy.of(summary))
        } else {
            binding.entropy.isVisible = false
        }
        binding.btnCompress.isVisible = !isGroup && summary.isNotBlank()
        binding.btnCompress.isEnabled = !compressing && !rewriting
        binding.btnCompress.text = if (compressing) "压缩中…" else "压缩摘要"
        binding.btnRewrite.isVisible = !isGroup && summary.isNotBlank()
        binding.btnRewrite.isEnabled = !compressing && !rewriting
        binding.btnRewrite.text = if (rewriting) "改写中…" else "改写得更短"
    }

    /** 手动压缩：不读新消息、不推进游标，只把已有摘要压短。 */
    private fun compressSummary() {
        val comp = companion ?: return
        val conv = conversation ?: return
        if (compressing) return
        if (!SingleChatSummarizer.needsCompression(summary)) {
            Toast.makeText(
                this@ChatSummaryActivity,
                "当前摘要 ${summary.length} 字，还没到 800 字，不用压缩",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        compressing = true
        render()
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    SingleChatSummarizer.compressNow(db, AiServiceResolver(db), comp, conv.id)
                }
            }
            compressing = false
            result.onSuccess { compressed ->
                if (compressed == null) {
                    render()
                    Toast.makeText(
                        this@ChatSummaryActivity,
                        "压缩失败：摘要可能还不够长，或模型没有返回内容",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    Toast.makeText(
                        this@ChatSummaryActivity,
                        "已压缩到 ${compressed.length} 字",
                        Toast.LENGTH_SHORT,
                    ).show()
                    load()
                }
            }.onFailure {
                render()
                Toast.makeText(
                    this@ChatSummaryActivity,
                    "压缩失败：${it.message ?: "请稍后再试"}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** 手动改写：不受 800 字限制，换更短的说法，不读新消息、不推进游标。 */
    private fun rewriteSummary() {
        val comp = companion ?: return
        val conv = conversation ?: return
        if (compressing || rewriting) return
        rewriting = true
        render()
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    SingleChatSummarizer.rewriteNow(db, AiServiceResolver(db), comp, conv.id)
                }
            }
            rewriting = false
            result.onSuccess { rewritten ->
                if (rewritten == null) {
                    render()
                    Toast.makeText(
                        this@ChatSummaryActivity,
                        "改写失败：摘要还太短，或模型没有返回更短的内容",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    Toast.makeText(
                        this@ChatSummaryActivity,
                        "已改写为 ${rewritten.length} 字",
                        Toast.LENGTH_SHORT,
                    ).show()
                    load()
                }
            }.onFailure {
                render()
                Toast.makeText(
                    this@ChatSummaryActivity,
                    "改写失败：${it.message ?: "请稍后再试"}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun setEnabled(checked: Boolean) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.appSettingsDao().setBool(ChatSummarySettings.KEY_ENABLED, checked)
                // 打开时如果已经攒够轮数，立刻补一次，不用再等下一轮
                if (checked) {
                    val comp = companion
                    val conv = conversation
                    if (comp != null && conv != null) {
                        runCatching {
                            SingleChatSummarizer.rollIfDue(db, AiServiceResolver(db), comp, conv.id)
                        }
                    }
                }
            }
            enabled = checked
            load()
            Toast.makeText(
                this@ChatSummaryActivity,
                if (checked) "已开启聊天摘要" else "已关闭聊天摘要",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private class Snapshot(
        val conversation: ConversationEntity?,
        val companion: CompanionEntity?,
        val enabled: Boolean,
    )

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
        private const val EXTRA_CONVERSATION_ID = "conversationId"
        private const val EXTRA_IS_GROUP = "isGroup"

        fun intent(
            context: Context,
            companionId: Long,
            conversationId: Long,
            isGroup: Boolean,
        ): Intent = Intent(context, ChatSummaryActivity::class.java)
            .putExtra(EXTRA_COMPANION_ID, companionId)
            .putExtra(EXTRA_CONVERSATION_ID, conversationId)
            .putExtra(EXTRA_IS_GROUP, isGroup)
    }
}
