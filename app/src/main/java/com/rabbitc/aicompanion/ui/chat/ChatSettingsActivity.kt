package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.PersonaSettings
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.mood.MoodBadge
import com.rabbitc.aicompanion.core.mood.MoodCurve
import com.rabbitc.aicompanion.core.mood.MoodDynamics
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.summary.SingleChatSummarizer
import com.rabbitc.aicompanion.core.export.ConversationExporter
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.databinding.ActivityChatSettingsBinding
import com.rabbitc.aicompanion.databinding.ItemSettingsRowBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.MindReadingHint
import com.rabbitc.aicompanion.ui.companion.CompanionDuplicateActivity
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 聊天设置页（QQ「聊天设置」同款版式：分组白卡片、图标行、末端红字）。
 *
 * 从聊天页标题栏右上角「≡」进来，管三件事：
 * 1. **这段会话的状态**——置顶 / 隐藏；
 * 2. **聊天背景**——原来是标题栏上的调色板，作为「设置」挪进来才不占地方；
 * 3. **导出会话**——把消息渲染成 md / txt 交给系统文件选择器保存。
 *
 * 状态挂在 `companions` 上（列表一行是一个角色，不是一个会话），一个角色只有一段会话。
 */
class ChatSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatSettingsBinding
    private lateinit var db: AppDatabase

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }

    private var companion: CompanionEntity? = null
    private var conversation: ConversationEntity? = null

    /** 单聊角色的心情事件，只在渲染心情卡时用。 */
    private var moodEvents: List<MoodEventEntity> = emptyList()

    /** 待写入的导出内容：等系统文件选择器回来才真正落盘。 */
    private var pendingExport: String? = null

    private val mdSaver = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri -> writePending(uri) }

    private val txtSaver = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> writePending(uri) }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityChatSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.headTitle.text = "聊天设置"
        binding.rowCompanionEdit.root.setOnClickListener {
            startActivity(CompanionEditActivity.intent(this, companionId))
        }
        binding.rowCopy.root.setOnClickListener {
            startActivity(CompanionDuplicateActivity.intent(this, companionId))
        }
        binding.btnDeleteCompanion.setOnClickListener { confirmDeleteCompanion() }
        binding.rowSearch.root.setOnClickListener { openHistorySearch() }
        binding.rowSummary.root.setOnClickListener { openChatSummary() }
        binding.rowExportMd.root.setOnClickListener { startExport(asMarkdown = true) }
        binding.rowExportCharacter.root.setOnClickListener {
            startActivity(CompanionDuplicateActivity.intentExport(this, companionId))
        }
        binding.btnClear.setOnClickListener { confirmClear() }

        load()
    }

    /**
     * 页面重新回到前台时刷新数据或状态。
     * 回到前台时数据可能已被其他页面改动，需重新读取。
     */
    override fun onResume() {
        super.onResume()
        // 从相册选完图 / 导出完回来，状态可能已经变了，统一在这里刷一次
        load()
    }

    // ---------- 读取与渲染 ----------

    /**
     * 从数据源加载数据。
     */
    private fun load() {
        lifecycleScope.launch {
            val snap = withContext(Dispatchers.IO) {
                val comp = db.companionDao().getById(companionId)
                val conv = db.conversationDao().getLatest(companionId)
                // 心情卡被全局开关关掉，或本角色关闭情绪系统时都不必读事件；
                // 这里只省一次查询，已有 mood_events 保留，重新开启后可恢复。
                val showMood = comp != null &&
                    UserPrefs.showChatMood(this@ChatSettingsActivity) &&
                    PersonaSettings.moodEnabledOf(comp.personalityJson)
                val events = if (!showMood) {
                    emptyList()
                } else {
                    db.moodEventDao().getByCompanion(companionId)
                }
                Snapshot(comp, conv, events)
            }
            companion = snap.companion
            conversation = snap.conversation
            moodEvents = snap.moodEvents
            render()
        }
    }

    /** 一次读齐页面要的状态，免得四个 `withContext` 把 load 撑成一堆胶水。 */
    private class Snapshot(
        val companion: CompanionEntity?,
        val conversation: ConversationEntity?,
        val moodEvents: List<MoodEventEntity>,
    )

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        binding.rowCompanionEdit.root.isVisible = true
        // ---- 心情卡双层门控 ----
        // 全局「聊天设置显示 Ta 的心情」必须开着，且本角色启用情绪系统；
        // 军师或手动关掉情绪的角色不展示曲线，避免给「不会情绪化」的顾问画心情脸。
        val roleMoodEnabled = companion
            ?.let { PersonaSettings.moodEnabledOf(it.personalityJson) } ?: false
        binding.cardMood.root.isVisible = UserPrefs.showChatMood(this) && roleMoodEnabled
        binding.rowCopy.root.isVisible = true
        binding.dividerCopy.isVisible = true
        binding.btnDeleteCompanion.isVisible = true

        bindRow(binding.rowCompanionEdit, R.drawable.ic_settings, "角色与关系设置")
        if (binding.cardMood.root.isVisible) renderMoodCard()
        bindRow(binding.rowCopy, R.drawable.ic_copy, "复制这个角色")
        bindRow(binding.rowSummary, R.drawable.ic_chat, "聊天记忆")
        bindRow(binding.rowSearch, R.drawable.ic_search, "查找聊天记录")
        bindRow(binding.rowExportMd, R.drawable.ic_export, "导出聊天记录")
        bindRow(binding.rowExportCharacter, R.drawable.ic_robot, "导出角色信息")
    }

    /**
     * 顶部心情卡（只展示，不响应点击）：由心情事件惰性算出，没有事件也落「平静」。
     *
     * 圆脸按三档 [com.rabbitc.aicompanion.core.mood.MoodGrade] 画表情，文字则取 [MoodBadge.detail] 的具体心情词
     * （如「雀跃」「有点在意」「闷住了」），比「好 / 平静 / 差」更贴近当下状态；
     * 提示词仍读三档 [MoodBadge.label]，UI 文案与模型口径互不牵动。
     * 默认显示，但可在「设置 → 聊天显示」里关掉；叠加角色级 `moodEnabled` 门控后，
     * 军师或关闭情绪的角色连卡片都不展示。曲线无事件时整条隐藏，
     * 不占版面、也不补空状态说明；数值与曲线都只在这一页呈现。
     */
    private fun renderMoodCard() {
        val c = companion ?: return
        if (!PersonaSettings.moodEnabledOf(c.personalityJson)) return
        val now = System.currentTimeMillis()
        val profile = MoodProfile.from(c.personalityJson)
        val badge = MoodBadge.of(MoodDynamics.at(moodEvents, profile, now))
        binding.cardMood.moodFace.setGrade(badge.grade)
        binding.cardMood.moodBadge.text = "此刻心情：${badge.detail}"
    }

    /** 一行的通用绑定：图标 + 标题 +（可选）右侧值 + 箭头。 */
    private fun bindRow(
        row: ItemSettingsRowBinding,
        icon: Int,
        title: String,
        value: String = "",
        subtitle: String = "",
    ) {
        row.rowIcon.setImageResource(icon)
        row.rowTitle.text = title
        row.rowSubtitle.text = subtitle
        row.rowSubtitle.isVisible = subtitle.isNotBlank()
        row.rowValue.text = value
        row.rowValue.isVisible = value.isNotBlank()
        row.rowSwitch.isVisible = false
        row.rowArrow.isVisible = true
    }

    // ---------- 关于 Ta ----------

    /** 查找聊天记录：还没有会话行时直接提示，不打开空白页。 */
    private fun openHistorySearch() {
        val target = conversation ?: run {
            Toast.makeText(this, "这段聊天还没有记录", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(ChatHistorySearchActivity.intent(this, target.id, companionId))
    }

    /**
     * 聊天记忆入口：跳转前先过一道「读心术」确认框。
     *
     * 记忆是 Ta 的摘要而不是聊天记录，先提醒一次分寸；只有「同意」或「不再提示」
     * 才真正进页，取消则留在聊天设置页。「不再提示」写进 [MindReadingHint]，
     * 之后点同一入口直接跳转，不再打扰。
     */
    private fun openChatSummary() {
        lifecycleScope.launch {
            val hidden = withContext(Dispatchers.IO) {
                MindReadingHint.isHidden(db, MindReadingHint.KEY_MEMORY)
            }
            if (hidden) {
                enterChatSummary()
                return@launch
            }
            MaterialAlertDialogBuilder(this@ChatSettingsActivity, R.style.Theme_Companion_Dialog)
                .setTitle("你是否决定查看Ta的聊天记录")
                .setMessage("我怕你知道得有点太多了，偶尔装作不知道也是一种温柔。")
                .setPositiveButton("同意查看") { _, _ -> enterChatSummary() }
                .setNeutralButton("不再提示") { _, _ ->
                    // 先落库再跳转：否则用户返回后立刻再点入口，可能又弹一次
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            MindReadingHint.hide(db, MindReadingHint.KEY_MEMORY)
                        }
                        enterChatSummary()
                    }
                }
                .setNegativeButton("不看了", null)
                .show()
        }
    }

    /** 真正打开聊天记忆页；入口确认和跳过确认都走这里，避免两处拼 Intent。 */
    private fun enterChatSummary() {
        startActivity(
            ChatSummaryActivity.intent(
                context = this,
                companionId = companionId,
                conversationId = conversation?.id ?: 0L,
            ),
        )
    }

    /** 删除角色：消息留本地但不再展示。 */
    private fun confirmDeleteCompanion() {
        val target = companion ?: return
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除「${target.name}」？")
            .setMessage("聊天记录与画像保留在本机，但不会再展示，且无法恢复。")
            .setPositiveButton("删除") { _, _ -> deleteCompanion(target.id) }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 删除Companion。
     *
     * @param id 标识
     */
    private fun deleteCompanion(id: Long) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.companionDao().delete(id)
            }
            Toast.makeText(this@ChatSettingsActivity, "已删除", Toast.LENGTH_SHORT).show()
            // 直接回主界面（消息列表）：CLEAR_TOP 会把设置页和它下面的聊天页一起收掉，
            // 否则用户按返回会落到一段「角色已经不存在」的空聊天上
            backToHome()
        }
    }

    /**
     * 回主界面（消息列表），并把聊天页 / 设置页一起从栈里收掉。
     *
     * 用 `CLEAR_TOP`：这里的目的正是「把目标之上的 Activity 全部销毁」。
     * 删除类操作必须把上层页面一起收掉：聊天对象已经没了，留着只会返回一个空壳页。
     */
    private fun backToHome() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    // 背景选择已拆到独立页 ChatBackgroundActivity：点「聊天背景」行直接跳过去，这里不承载 picker。

    // ---------- 导出 ----------

    /**
     * 导出：先在本机把消息渲染成文本，再交给系统文件选择器决定存哪儿。
     *
     * 用 SAF 而不是自己往 `Downloads` 里写文件：Android 10 起分区存储不允许，
     * 走系统选择器也不用申请任何存储权限。
     */
    private fun startExport(asMarkdown: Boolean) {
        lifecycleScope.launch {
            val export = withContext(Dispatchers.IO) { buildExport(asMarkdown) }
            if (export == null) {
                Toast.makeText(this@ChatSettingsActivity, "这段会话还是空的，没什么可导出", Toast.LENGTH_SHORT).show()
                return@launch
            }
            pendingExport = export.text
            if (asMarkdown) mdSaver.launch(export.fileName) else txtSaver.launch(export.fileName)
        }
    }

    /**
     * Export 类。
     */
    private class Export(val text: String, val fileName: String)

    /**
     * 构建导出。
     *
     * @param asMarkdown 是否导出为 Markdown
     * @return Export? 类型结果
     */
    private suspend fun buildExport(asMarkdown: Boolean): Export? {
        val target = conversation?.id ?: 0L
        if (target <= 0L) return null
        val messages: List<MessageEntity> = db.messageDao().getByConversation(target)
        if (messages.isEmpty()) return null

        val name = companion?.name ?: "Ta"
        val title = "和${name}的会话"
        val lines = ConversationExporter.lines(messages, companionName = name)
        val text = if (asMarkdown) {
            ConversationExporter.toMarkdown(lines, title)
        } else {
            ConversationExporter.toText(lines, title)
        }
        return Export(text, ConversationExporter.fileName(name, ext = if (asMarkdown) "md" else "txt"))
    }

    /**
     * 写入Pending。
     *
     * @param uri 资源 URI
     */
    private fun writePending(uri: Uri?) {
        val text = pendingExport
        pendingExport = null
        if (uri == null || text == null) return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val stream = runCatching { contentResolver.openOutputStream(uri) }.getOrNull()
                if (stream == null) {
                    false
                } else {
                    runCatching { stream.use { it.write(text.toByteArray(Charsets.UTF_8)) } }.isSuccess
                }
            }
            Toast.makeText(
                this@ChatSettingsActivity,
                if (ok) "已导出，共 ${text.length} 字" else "写入失败，换个位置再试一次",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // ---------- 删除聊天记录 ----------

    /**
     * 删记录 = 清空消息，**不删会话**（会话删了角色就回到「打个招呼吧」，那是另一件事）。
     *
     * 不可恢复，所以必须二次确认；按钮用危险色，和上面几行的良性操作区分开。
     */
    private fun confirmClear() {
        val target = conversation?.id ?: 0L
        if (target <= 0L) {
            Toast.makeText(this, "还没有聊天记录", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除聊天记录")
            .setMessage("这段会话的所有消息都会被删除，且无法恢复。\n\n只清空消息，会话和角色本身保留。")
            .setPositiveButton("删除") { _, _ -> clearMessages(target) }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 清空消息。
     *
     * @param target 目标
     */
    private fun clearMessages(target: Long) {
        lifecycleScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                val rows = db.messageDao().getByConversation(target).size
                db.messageDao().deleteByConversation(target)
                // 摘要和游标一起作废：留着旧摘要会让角色「记得」已经不存在的对话
                db.conversationDao().setSummary(target, "", 0)
                rows
            }
            Toast.makeText(this@ChatSettingsActivity, "已删除 $deleted 条消息", Toast.LENGTH_SHORT).show()
            load()
        }
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"

        /** 打开单聊的设置页：只传角色，会话由角色反查（一个角色只有一段会话）。 */
        fun intentSingle(context: Context, companionId: Long): Intent =
            Intent(context, ChatSettingsActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
