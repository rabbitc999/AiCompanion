package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
import com.rabbitc.aicompanion.core.summary.SummarySections
import com.rabbitc.aicompanion.core.summary.UserSummaryEdit
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityChatSummaryBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 聊天记忆页（原「聊天摘要」）。
 *
 * 单聊：20 轮之外的旧对话压成 ≤1200 Token 记忆，超过 960 Token（80%）会自动压缩；默认开启、每推荐 8 轮更新。
 * 页面里可以「压缩记忆」（达到阈值调模型压短），也可以自己「改写记忆」/「删除记忆」——
 * 后两步只动文本、不动游标，不走模型。群聊记忆由引擎每 10 轮滚动，这里只能改写/删除，不给压缩和开关。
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
    private var thinking = ChatSummarySettings.DEFAULT_THINKING
    private var summary = ""
    private var saving = false

    /** 当前摘要调用要用的思考模式；开关只影响摘要，不动聊天的思考设置。 */
    private val summaryThinkingMode: Int get() = ChatSummarySettings.thinkingMode(thinking)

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
        binding.headTitle.text = if (isGroup) "群聊记忆" else "聊天记忆"

        binding.summarySwitch.setOnCheckedChangeListener { _, checked ->
            if (!isGroup && checked != enabled) setEnabled(checked)
        }
        binding.thinkingSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != thinking) setThinking(checked)
        }
        binding.btnCompress.setOnClickListener { compressMemory() }
        binding.btnEdit.setOnClickListener { guardMemoryEdit { openMemoryEditor() } }
        binding.btnDelete.setOnClickListener { guardMemoryEdit { confirmDelete() } }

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
                val think = db.appSettingsDao().getBool(
                    ChatSummarySettings.KEY_THINKING, ChatSummarySettings.DEFAULT_THINKING,
                )
                Snapshot(conv, comp, on, think)
            }
            conversation = snapshot.conversation
            companion = snapshot.companion
            enabled = snapshot.enabled
            thinking = snapshot.thinking
            summary = snapshot.conversation?.summary.orEmpty()
            render()
        }
    }

    private fun render() {
        binding.switchRow.isVisible = !isGroup
        binding.spline.isVisible = !isGroup
        binding.summarySwitch.setOnCheckedChangeListener(null)
        binding.summarySwitch.isChecked = enabled
        binding.summarySwitch.setOnCheckedChangeListener { _, checked ->
            if (!isGroup && checked != enabled) setEnabled(checked)
        }

        // 思考开关只跟单聊记忆的自动归纳有关：群聊由引擎维护，不开这个入口
        binding.thinkingRow.isVisible = !isGroup
        binding.thinkingSwitch.setOnCheckedChangeListener(null)
        binding.thinkingSwitch.isChecked = thinking
        binding.thinkingSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != thinking) setThinking(checked)
        }

        binding.title.text = if (isGroup) "群聊记忆" else "自动更新聊天记忆"

        // 单聊摘要按「当前仍成立 / 过往 / 核心信息点」拆成三块看；群聊和没有标签的旧摘要整段看。
        // 只是显示方式，库里和 prompt 里仍是一行，不动游标。
        val sections = SummarySections.parse(summary)
        val showSections = !isGroup && sections.isSegmented
        binding.sectionList.isVisible = showSections
        binding.summaryText.isVisible = !showSections
        if (showSections) {
            bindSection(binding.currentText, sections.current)
            bindSection(binding.pastText, sections.past)
            bindSection(binding.coreText, sections.core)
        } else {
            binding.summaryText.text = when {
                summary.isNotBlank() -> summary
                isGroup -> "群聊还没有记忆。可以点下面「添加记忆」自己写一条，或等聊满约 " +
                    "${GroupSummarizer.CURSOR_STEP} 轮自动生成。"
                else -> "还没有记忆。可以点下面「添加记忆」自己写一条，或等聊满 20 轮后再攒 " +
                    "${SingleChatSummarizer.RECOMMENDED_STEP} 轮自动生成。"
            }
            binding.summaryText.alpha = if (summary.isBlank()) 0.6f else 1f
        }
        if (summary.isNotBlank()) {
            binding.entropy.isVisible = true
            binding.entropy.text = SummaryEntropy.label(SummaryEntropy.of(summary))
        } else {
            binding.entropy.isVisible = false
        }
        // AI 压缩只给单聊：群聊记忆由引擎滚动维护，不走这条路径
        val showCompress = !isGroup && summary.isNotBlank()
        binding.btnCompress.isVisible = showCompress
        binding.btnCompress.isEnabled = !saving
        binding.btnCompress.text = if (saving) "压缩中…" else "压缩记忆"

        // 添加 / 改写记忆：单聊群聊都能用。没有摘要时也能从零写一条（见 MemoryEditActivity 的 isNew）
        val hasSummary = summary.isNotBlank()
        binding.btnEdit.isVisible = true
        binding.btnEdit.isEnabled = !saving
        binding.btnEdit.text = if (hasSummary) "改写记忆" else "添加记忆"
        binding.btnDelete.isVisible = hasSummary
        binding.btnDelete.isEnabled = !saving

        // 分隔线只夹在两行可见操作之间，避免群聊（无压缩）时出现孤零零的线
        binding.dividerBeforeEdit.isVisible = showCompress
        binding.dividerBeforeDelete.isVisible = hasSummary
    }

    /** 空段留「暂无」占位，三段结构始终看得到；灰一点表示这段还没写。 */
    private fun bindSection(view: TextView, content: String) {
        view.text = content.ifBlank { "暂无" }
        view.alpha = if (content.isBlank()) 0.6f else 1f
    }

    /**
     * AI 压缩记忆：不读新消息、不推进游标，只把已有记忆压短。
     *
     * 达到压缩阈值（960 Token）才真正调模型，低于门槛只提示，免得白花一次调用；思考模式跟随本页开关。
     */
    private fun compressMemory() {
        val comp = companion ?: return
        val conv = conversation ?: return
        if (saving) return
        if (!SingleChatSummarizer.needsCompression(summary)) {
            Toast.makeText(
                this@ChatSummaryActivity,
                "当前记忆 ${SingleChatSummarizer.tokenCount(summary)} Token，还没到 ${SingleChatSummarizer.COMPRESS_TRIGGER} Token，不用压缩",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        saving = true
        render()
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    SingleChatSummarizer.compressNow(
                        db, AiServiceResolver(db), comp, conv.id, summaryThinkingMode,
                    )
                }
            }
            saving = false
            result.onSuccess { compressed ->
                if (compressed == null) {
                    render()
                    Toast.makeText(
                        this@ChatSummaryActivity,
                        "压缩失败：记忆可能还不够长，或模型没有返回内容",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    Toast.makeText(
                        this@ChatSummaryActivity,
                        "已压缩到 ${SingleChatSummarizer.tokenCount(compressed)} Token",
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

    /**
     * 手动改记忆前的提醒。
     *
     * 只拦人主动写 / 删（AI 自动滚动照旧）：写进去的内容会被 Ta 当成真事，
     * 后面的对话都跟着变，所以先说清楚。「不再提示」单聊 / 群聊分开记（见 [memoryWarningKey]）。
     */
    /** 提醒开关的键：单聊 / 群聊分开存，避免一处「不再提示」把另一处也关掉。 */
    private fun memoryWarningKey(): String =
        if (isGroup) "memory_edit_warning_hidden_group" else "memory_edit_warning_hidden_single"

    private fun guardMemoryEdit(action: () -> Unit) {
        // 单聊 / 群聊各记一份：关掉其中一个的提醒，不该顺带把另一个也静音。
        val hiddenKey = memoryWarningKey()
        lifecycleScope.launch {
            val hidden = withContext(Dispatchers.IO) {
                db.appSettingsDao().getBool(hiddenKey, false)
            }
            if (hidden) {
                action()
                return@launch
            }
            val pad = (20 * resources.displayMetrics.density).toInt()
            val noMore = CheckBox(this@ChatSummaryActivity).apply {
                text = "不再提示"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.qq_text))
            }
            val box = FrameLayout(this@ChatSummaryActivity).apply {
                setPadding(pad, pad / 4, pad, 0)
                addView(
                    noMore,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            val who = if (isGroup) "群里的 AI" else "Ta"
            MaterialAlertDialogBuilder(this@ChatSummaryActivity, R.style.Theme_Companion_Dialog)
                .setTitle(if (isGroup) "要改群聊记忆了" else "要改 Ta 的记忆了")
                .setMessage(
                    "这里自由度很高，但也容易玩脱：写进去的内容，$who 会当成真事，" +
                        "之后的对话都跟着变。\n\n想清楚再继续。",
                )
                .setView(box)
                .setPositiveButton("继续") { _, _ ->
                    if (noMore.isChecked) {
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                db.appSettingsDao().setBool(hiddenKey, true)
                            }
                        }
                    }
                    action()
                }
                .setNegativeButton("先不改", null)
                .show()
        }
    }

    /**
     * 打开记忆编辑页：有记忆就是改写，没记忆就是从零添加。
     *
     * 新建角色还没聊过时没有会话行，而摘要挂在会话上——这时先建一条空会话再跳，
     * 否则 MemoryEditActivity 拿到 conversationId=0 会存不进去。
     */
    private fun openMemoryEditor() {
        if (saving) return
        lifecycleScope.launch {
            val convId = withContext(Dispatchers.IO) {
                conversation?.id ?: run {
                    if (companionId <= 0L) return@withContext 0L
                    val comp = db.companionDao().getById(companionId) ?: return@withContext 0L
                    db.conversationDao().upsert(
                        ConversationEntity(
                            companionId = companionId,
                            title = "与${comp.name}的对话",
                        ),
                    )
                }
            }
            if (convId <= 0L) {
                Toast.makeText(this@ChatSummaryActivity, "还没有可编辑的会话", Toast.LENGTH_SHORT).show()
                return@launch
            }
            startActivity(MemoryEditActivity.intent(this@ChatSummaryActivity, convId, isGroup, isNew = summary.isBlank()))
        }
    }

    /** 删除记忆：清空文本但保留游标，被删掉的旧对话不会再被摘要回来。 */
    private fun confirmDelete() {
        val convId = conversation?.id ?: return
        if (saving) return
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(if (isGroup) "删除群聊记忆？" else "删除聊天记忆？")
            .setMessage(
                "这段摘要会被清空，角色将不再记得里面的事。" +
                    "已经聊过的内容不会被重新摘要回来——想留住，就先改写而不是删除。"
            )
            .setPositiveButton("删除记忆") { _, _ ->
                saving = true
                render()
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        UserSummaryEdit.clear(db, convId)
                    }
                    saving = false
                    load()
                    Toast.makeText(this@ChatSummaryActivity, "记忆已删除", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 记忆归纳思考开关：只存设置，下一次自动滚动生效。 */
    private fun setThinking(checked: Boolean) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.appSettingsDao().setBool(ChatSummarySettings.KEY_THINKING, checked)
            }
            thinking = checked
            render()
            Toast.makeText(
                this@ChatSummaryActivity,
                if (checked) "记忆归纳已开启思考" else "记忆归纳已关闭思考",
                Toast.LENGTH_SHORT,
            ).show()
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
                            SingleChatSummarizer.rollIfDue(
                                db, AiServiceResolver(db), comp, conv.id, summaryThinkingMode,
                            )
                        }
                    }
                }
            }
            enabled = checked
            load()
            Toast.makeText(
                this@ChatSummaryActivity,
                if (checked) "已开启聊天记忆" else "已关闭聊天记忆",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private class Snapshot(
        val conversation: ConversationEntity?,
        val companion: CompanionEntity?,
        val enabled: Boolean,
        val thinking: Boolean,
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
