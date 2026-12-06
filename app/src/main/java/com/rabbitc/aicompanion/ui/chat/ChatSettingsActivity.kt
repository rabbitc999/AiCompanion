package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.ui.memory.MemoryActivity
import com.rabbitc.aicompanion.ui.soul.SoulActivity
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AppSettingsEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.companion.CompanionDuplicator
import com.rabbitc.aicompanion.core.export.ConversationExporter
import com.rabbitc.aicompanion.databinding.ActivityChatSettingsBinding
import com.rabbitc.aicompanion.databinding.ItemSettingsRowBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import com.rabbitc.aicompanion.ui.group.GroupEditActivity
import com.rabbitc.aicompanion.ui.relation.RelationActivity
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
 * 单聊和群聊共用这一页：单聊的状态挂在 `companions` 上，群聊挂在 `conversations` 上，
 * 两边只是 DAO 调用不同，界面完全一致。
 */
class ChatSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatSettingsBinding
    private lateinit var db: AppDatabase

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }

    /** 群聊（AGENTS.md §11）：状态挂会话上，导出时发言人取消息快照。 */
    private val isGroup: Boolean get() = conversationId > 0

    private var companion: CompanionEntity? = null
    private var conversation: ConversationEntity? = null

    /** 当前背景下标；从相册选完图会直接改它，所以单独存一份。 */
    private var backgroundIndex: Int = 0

    /** 群成员数，只用来在「群设置」这一行显示「N 人」。 */
    private var memberCount: Int = 0

    /** 待写入的导出内容：等系统文件选择器回来才真正落盘。 */
    private var pendingExport: String? = null

    private val mdSaver = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri -> writePending(uri) }

    private val txtSaver = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> writePending(uri) }

    private val bgPicker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { ChatBackgrounds.save(this@ChatSettingsActivity, uri) }
            if (saved) {
                persistBackground(ChatBackgrounds.CUSTOM_INDEX)
            } else {
                Toast.makeText(this@ChatSettingsActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        }
    }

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
        binding.headTitle.text = if (isGroup) "群聊设置" else "聊天设置"
        binding.rowCompanionEdit.root.setOnClickListener {
            startActivity(CompanionEditActivity.intent(this, companionId))
        }
        binding.rowRelation.root.setOnClickListener { openRelation() }
        // 长期记忆 / 记忆画像：进去只显示这个角色（传 companionId，页面自己收起角色筛选条）
        binding.rowMemory.root.setOnClickListener {
            startActivity(MemoryActivity.intent(this, companionId))
        }
        binding.rowSoul.root.setOnClickListener {
            startActivity(SoulActivity.intent(this, companionId))
        }
        binding.rowCopy.root.setOnClickListener { duplicateCompanion() }
        binding.btnDeleteCompanion.setOnClickListener { confirmDeleteCompanion() }
        binding.btnDissolveGroup.setOnClickListener { confirmDissolveGroup() }
        binding.rowGroupEdit.root.setOnClickListener {
            startActivity(GroupEditActivity.intent(this, conversationId))
        }
        binding.rowHide.root.setOnClickListener { toggleHidden() }
        binding.rowBackground.root.setOnClickListener { showBackgroundPicker() }
        binding.rowExportMd.root.setOnClickListener { startExport(asMarkdown = true) }
        binding.rowExportTxt.root.setOnClickListener { startExport(asMarkdown = false) }
        binding.btnClear.setOnClickListener { confirmClear() }

        load()
    }

    override fun onResume() {
        super.onResume()
        // 从相册选完图 / 导出完回来，状态可能已经变了，统一在这里刷一次
        load()
    }

    // ---------- 读取与渲染 ----------

    private fun load() {
        lifecycleScope.launch {
            val snap = withContext(Dispatchers.IO) {
                val comp = if (isGroup) null else db.companionDao().getById(companionId)
                val conv = if (isGroup) {
                    db.conversationDao().getById(conversationId)
                } else {
                    db.conversationDao().getLatest(companionId)
                }
                val bg = db.appSettingsDao().get(ChatBackgrounds.key(isGroup))?.value?.toIntOrNull() ?: 0
                val members = if (isGroup) db.groupMemberDao().getByConversation(conversationId).size else 0
                Snapshot(comp, conv, bg, members)
            }
            companion = snap.companion
            conversation = snap.conversation
            backgroundIndex = snap.background
            memberCount = snap.memberCount
            if (isGroup && conversation == null) {
                // 会话已经不在了（比如另一端解散了群）：没有可设置的东西，直接退出去
                Toast.makeText(this@ChatSettingsActivity, "这段会话已经不在了", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            render()
        }
    }

    /** 一次读齐页面要的状态，免得四个 `withContext` 把 load 撑成一堆胶水。 */
    private class Snapshot(
        val companion: CompanionEntity?,
        val conversation: ConversationEntity?,
        val background: Int,
        val memberCount: Int,
    )

    private fun render() {
        val pinned = if (isGroup) conversation?.pinned == true else companion?.pinned == true
        val hidden = if (isGroup) conversation?.hidden == true else companion?.hidden == true

        // 「关于 Ta」只对单聊存在（群没有角色设定 / 关系档案）；
        // 长期记忆 / 记忆画像的入口留在角色那边，这里再放一遍会变成两个入口互相打架
        binding.cardAbout.isVisible = !isGroup
        // 删角色 / 解散群聊只在各自的模式下出现
        binding.btnDeleteCompanion.isVisible = !isGroup
        binding.btnDissolveGroup.isVisible = isGroup
        if (!isGroup) {
            bindRow(
                row = binding.rowCompanionEdit,
                icon = R.drawable.ic_settings,
                title = "角色设置",
                value = "性格 / 表达方式",
            )
            bindRow(
                row = binding.rowRelation,
                icon = R.drawable.ic_heart,
                title = "关系与好感度",
                value = companion?.relationshipStage.orEmpty(),
            )
            bindRow(binding.rowMemory, R.drawable.ic_memory, "长期记忆")
            bindRow(binding.rowSoul, R.drawable.ic_insight, "记忆画像")
            bindRow(
                row = binding.rowCopy,
                icon = R.drawable.ic_copy,
                title = "复制这个角色",
                value = "关系从初识开始",
            )
        }

        binding.cardGroup.isVisible = isGroup
        if (isGroup) {
            bindRow(
                row = binding.rowGroupEdit,
                icon = R.drawable.ic_edit,
                title = "群设置",
                value = if (memberCount > 0) "${memberCount + 1} 人" else "",
            )
        }

        bindRow(binding.rowPin, R.drawable.ic_pin, "置顶聊天")
        // 这一行是开关型：右侧只有开关，不再画箭头（两个都画会像能点进去）
        binding.rowPin.rowArrow.isVisible = false
        // 先摘监听再改选中态：否则 setChecked 会被当成用户点击，回写库、再弹一个 Toast
        binding.rowPin.rowSwitch.setOnCheckedChangeListener(null)
        binding.rowPin.rowSwitch.isChecked = pinned
        binding.rowPin.rowSwitch.isVisible = true
        binding.rowPin.rowSwitch.setOnCheckedChangeListener { _, checked -> setPinned(checked) }
        // 点整行也算切换：QQ 里这一行是「点哪儿都能开」，只有开关反而难点
        binding.rowPin.root.setOnClickListener { binding.rowPin.rowSwitch.toggle() }

        bindRow(
            row = binding.rowHide,
            icon = R.drawable.ic_hide,
            title = if (hidden) "取消隐藏会话" else "隐藏会话",
            value = if (hidden) "在隐藏会话里" else "",
        )

        bindRow(
            row = binding.rowBackground,
            icon = R.drawable.ic_palette,
            title = "聊天背景",
            value = ChatBackgrounds.labelOf(backgroundIndex),
        )

        bindRow(binding.rowExportMd, R.drawable.ic_export, "导出为 Markdown", value = "分享给别人看")
        bindRow(binding.rowExportTxt, R.drawable.ic_text, "导出为纯文本", value = "存档 / 打印")
    }

    /** 一行的通用绑定：图标 + 标题 +（可选）右侧值 + 箭头。 */
    private fun bindRow(
        row: ItemSettingsRowBinding,
        icon: Int,
        title: String,
        value: String = "",
    ) {
        row.rowIcon.setImageResource(icon)
        row.rowTitle.text = title
        row.rowValue.text = value
        row.rowValue.isVisible = value.isNotBlank()
        row.rowSwitch.isVisible = false
        row.rowArrow.isVisible = true
    }

    // ---------- 会话状态 ----------

    private fun setPinned(pinned: Boolean) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (isGroup) db.conversationDao().setPinned(conversationId, pinned)
                else db.companionDao().setPinned(companionId, pinned)
            }
            Toast.makeText(
                this@ChatSettingsActivity,
                if (pinned) "已置顶，会排在最上面" else "已取消置顶",
                Toast.LENGTH_SHORT,
            ).show()
            load()
        }
    }

    /** 隐藏是「从消息列表收起来」，不是删除：角色 / 群和消息都还在。 */
    private fun toggleHidden() {
        val hidden = if (isGroup) conversation?.hidden == true else companion?.hidden == true
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (isGroup) db.conversationDao().setHidden(conversationId, !hidden)
                else db.companionDao().setHidden(companionId, !hidden)
            }
            Toast.makeText(
                this@ChatSettingsActivity,
                if (hidden) "已从「隐藏会话」放回消息列表" else "已收起，可在消息列表底部「隐藏会话」找回",
                Toast.LENGTH_SHORT,
            ).show()
            load()
        }
    }

    // ---------- 关于 Ta（关系与好感度） ----------

    /**
     * 长期记忆 / 记忆画像的入口统一留在角色那边；这里只留「关系」——
     * 它和这段对话绑得最紧（好感度就是聊出来的），聊天时想回看曲线的频率也最高。
     */
    private fun openRelation() {
        if (isGroup || companionId <= 0L) {
            Toast.makeText(this, "群聊没有关系档案", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(RelationActivity.intent(this, companionId))
    }

    /**
     * 复制角色：人设 / 服务 / 头像照搬，关系从「初识」开始，聊天记录和记忆都不带。
     *
     * 单聊口径是「一个角色一段会话」，所以想开新的一段就是复制角色（见 [CompanionDuplicator]）。
     * 副本建好不自动跳过去：用户常常是「先复制一份留着」，跳到新角色反而打断当前对话。
     */
    private fun duplicateCompanion() {
        val source = companion ?: return
        lifecycleScope.launch {
            val created = withContext(Dispatchers.IO) {
                var copyName = source.name + " 副本"
                var n = 2
                while (db.companionDao().findByName(copyName).isNotEmpty()) {
                    copyName = source.name + " 副本$n"
                    n++
                }
                val fresh = CompanionDuplicator.freshCopy(source, copyName)
                val id = db.companionDao().upsert(fresh)
                fresh.copy(id = id)
            }
            Toast.makeText(
                this@ChatSettingsActivity,
                "已复制「${created.name}」：同一个人，关系从初识开始",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    /** 删除角色：长期记忆一并删掉（和原来的角色页一致）；消息留本地但不再展示。 */
    private fun confirmDeleteCompanion() {
        val target = companion ?: return
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除「${target.name}」？")
            .setMessage("Ta 的长期记忆会一并删除，且无法恢复。\n\n聊天记录与画像保留在本机，但不会再展示。")
            .setPositiveButton("删除") { _, _ -> deleteCompanion(target.id) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun deleteCompanion(id: Long) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.memoryDao().deleteByCompanion(id)
                db.companionDao().delete(id)
            }
            Toast.makeText(this@ChatSettingsActivity, "已删除", Toast.LENGTH_SHORT).show()
            // 直接回主界面（消息列表）：CLEAR_TOP 会把设置页和它下面的聊天页一起收掉，
            // 否则用户按返回会落到一段「角色已经不存在」的空聊天上
            backToHome()
        }
    }

    // ---------- 解散群聊 ----------

    /**
     * 解散群：消息 / 成员 / 会话 / 群头像一起删（见 [GroupDissolve]）。
     *
     * 不可恢复所以必须二次确认；入口只在这里，群设置页里那个按钮已经撤掉。
     */
    private fun confirmDissolveGroup() {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("解散这个群？")
            .setMessage("群成员、群消息以及拼合的群头像都会被删除，且无法恢复。\n\n和这个群里的角色本身不受影响。")
            .setPositiveButton("解散") { _, _ ->
                lifecycleScope.launch {
                    GroupDissolve.dissolve(this@ChatSettingsActivity, db, conversationId)
                    Toast.makeText(this@ChatSettingsActivity, "群已解散", Toast.LENGTH_SHORT).show()
                    // 同删角色：直接回主界面，不留一页指向已消失的群
                    backToHome()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 回主界面（消息列表），并把聊天页 / 设置页一起从栈里收掉。
     *
     * 用 `CLEAR_TOP`：这里的目的正是「把目标之上的 Activity 全部销毁」。
     * 删除类操作必须把上层页面一起收掉：聊天对象已经没了，留着只会返回一个空壳页。
     */
    private fun backToHome() {
        startActivity(
            Intent(this, ConversationListActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    // ---------- 群管理 ----------

    // 世界观 / 角色扮演的编辑框不在这里：群设置页（GroupEditActivity）已经有一份，
    // 两处都能改只会让人怀疑「是不是两个不同的东西」，所以设置页只做跳转。

    // ---------- 背景 ----------

    private fun persistBackground(index: Int) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.appSettingsDao().put(AppSettingsEntity(ChatBackgrounds.key(isGroup), index.toString()))
            }
            // 本地先记住：聊天页 onResume 会重新读库刷背景，这里刷新是为了让「当前背景」文字立刻变
            backgroundIndex = index
            render()
        }
    }

    private fun showBackgroundPicker() {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(if (isGroup) "群聊背景" else "聊天背景")
            .setItems(ChatBackgrounds.labels()) { _, which ->
                if (which == ChatBackgrounds.CUSTOM_INDEX) {
                    bgPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                } else {
                    persistBackground(which)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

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

    private class Export(val text: String, val fileName: String)

    private suspend fun buildExport(asMarkdown: Boolean): Export? {
        val target = if (isGroup) conversationId else conversation?.id ?: 0L
        if (target <= 0L) return null
        val messages: List<MessageEntity> = db.messageDao().getByConversation(target)
        if (messages.isEmpty()) return null

        val title: String
        val baseName: String
        val lines: List<ConversationExporter.Line>
        if (isGroup) {
            title = conversation?.title?.ifBlank { "群聊" } ?: "群聊"
            baseName = title
            lines = ConversationExporter.lines(messages) { m ->
                when {
                    m.role == "user" -> "我"
                    m.role == "system" -> "系统"
                    // 名字是消息上的快照：改名 / 踢人都不回填历史，导出的就是当时的叫法
                    else -> m.senderName.ifBlank { "群友" }
                }
            }
        } else {
            val name = companion?.name ?: "Ta"
            title = "和${name}的会话"
            baseName = name
            lines = ConversationExporter.lines(messages, companionName = name)
        }

        val text = if (asMarkdown) {
            ConversationExporter.toMarkdown(lines, title)
        } else {
            ConversationExporter.toText(lines, title)
        }
        return Export(text, ConversationExporter.fileName(baseName, ext = if (asMarkdown) "md" else "txt"))
    }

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
        val target = if (isGroup) conversationId else conversation?.id ?: 0L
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
        private const val EXTRA_CONVERSATION_ID = "conversationId"

        /** 打开单聊的设置页：只传角色，会话由角色反查（一个角色只有一段会话）。 */
        fun intentSingle(context: Context, companionId: Long): Intent =
            Intent(context, ChatSettingsActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)

        /** 打开群聊的设置页：群聊的身份是会话 id。 */
        fun intentGroup(context: Context, conversationId: Long): Intent =
            Intent(context, ChatSettingsActivity::class.java)
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)
    }
}
