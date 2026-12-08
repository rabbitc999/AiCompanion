package com.rabbitc.aicompanion.ui.group

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.ui.chat.ChatActivity
import com.rabbitc.aicompanion.ui.chat.GroupAvatar
import com.rabbitc.aicompanion.databinding.ActivityGroupEditBinding
import com.rabbitc.aicompanion.databinding.ItemMemberPickBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 建群 / 群设置（同一个页面两种用途，AGENTS.md §11.8 / §11.10）。
 *
 * - 新建：[conversationId] = 0，勾选成员 + 群名（默认 = 成员名用「、」连接）+ 话题 + 轮数 +
 *   每个成员的作用（主持人 / 常驻 / 潜水 / 只读，默认第一个主持人）；
 * - 编辑：改群名 / 话题 / 轮数、改成员在群里的作用（主持人 / 常驻 / 潜水 / 只读）、踢人、邀请、解散。
 *
 * 立位卡是防「互相客气」的唯一手段，所以**每个成员都必须有一句**：不填就按人格标签自动生成一句。
 */
class GroupEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupEditBinding
    private lateinit var db: AppDatabase

    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    private val isCreate: Boolean get() = conversationId == 0L

    private var companions: List<CompanionEntity> = emptyList()
    private var conversation: ConversationEntity? = null
    private var members: List<GroupMemberEntity> = emptyList()

    /** 新建时勾选的成员（按勾选顺序）及其角色；编辑时没用到。 */
    private val picked = linkedMapOf<Long, String>()
    private val rows = linkedMapOf<Long, ItemMemberPickBinding>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityGroupEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)
        MetroInsets.padHead(binding.headBar)

        binding.headTitle.text = if (isCreate) "发起群聊" else "群设置"
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }
        binding.btnInvite.setOnClickListener { invite() }
        // 「解散这个群」已经挪到聊天设置页的危险操作里：这里只负责设定，不负责销毁
        binding.btnNewCompanion.setOnClickListener {
            startActivityForResult(CompanionEditActivity.intent(this, 0L), REQ_NEW_COMPANION)
        }
        binding.roundsSlider.addOnChangeListener { _, value, _ ->
            binding.roundsLabel.text = "机器人连续发言上限：${value.toInt()} 轮"
        }
        binding.nameLabel.text = if (isCreate) "群名（默认用成员名字拼）" else "群名"
        binding.nameInput.doAfterTextChanged {
            // 只有用户真的在输入框里打字才算「改过群名」，程序 setText 不算
            if (binding.nameInput.hasFocus()) nameTouched = true
        }

        lifecycleScope.launch { load() }
    }

    /** 正在改作用的成员 id：角色选择页回传后要写回这个人（建群时只改 picked）。 */
    private var pendingRoleCompanionId = 0L

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_NEW_COMPANION -> lifecycleScope.launch { load() }
            REQ_PICK_ROLE -> {
                val role = GroupRolePickActivity.pickedRole(resultCode, data) ?: return
                val companionId = pendingRoleCompanionId
                if (isCreate) {
                    if (picked.containsKey(companionId)) {
                        picked[companionId] = role
                        render()
                    }
                } else {
                    lifecycleScope.launch {
                        db.groupMemberDao().updateRole(conversationId, companionId, role)
                        reloadMembers()
                    }
                }
            }
        }
    }

    private suspend fun load() {
        companions = db.companionDao().getAll()
        if (isCreate) {
            // 轮数在建群时就能设：布局里滑块默认 12，直接放开
            binding.roundsGroup.isVisible = true
            render()
            return
        }
        conversation = db.conversationDao().getById(conversationId)
        members = db.groupMemberDao().getByConversation(conversationId)
        val conv = conversation ?: run { finish(); return }
        binding.nameInput.setText(conv.title)
        binding.topicInput.setText(conv.topic)
        binding.settingInput.setText(conv.setting)
        binding.roundsSlider.value = conv.maxRounds.toFloat().coerceIn(
            ConversationEntity.MIN_MAX_ROUNDS.toFloat(),
            ConversationEntity.MAX_ROUNDS_LIMIT.toFloat(),
        )
        binding.roundsLabel.text = "机器人连续发言上限：${conv.maxRounds} 轮"
        binding.nameLabel.text = "群名"
        binding.roundsGroup.isVisible = true
        binding.btnInvite.isVisible = true
        binding.emptyHint.isVisible = false
        render()
    }

    private fun render() {
        binding.memberList.removeAllViews()
        rows.clear()

        val inGroup = members.map { it.companionId }.toSet()
        val shown = if (isCreate) companions else companions.filter { it.id in inGroup }
        shown.forEach { c ->
            val row = ItemMemberPickBinding.inflate(layoutInflater, binding.memberList, false)
            AvatarLoader.bind(row.avatar, c.id, c.avatarUri)
            row.name.text = c.name
            val stance = members.firstOrNull { it.companionId == c.id }
                ?.let { GroupStanceEditor.stanceOrDefault(it.stance, c.personalityJson) }
                ?: GroupStanceEditor.stanceOrDefault("", c.personalityJson)
            row.subtitle.text = stance
            rows[c.id] = row
            if (isCreate) {
                val checked = picked.containsKey(c.id)
                row.check.isVisible = true
                row.check.isChecked = checked
                // 勾选后显示角色标签，点标签单独选角色（不触发整行的勾选切换）
                row.roleChip.isVisible = checked
                if (checked) {
                    row.roleChip.text = GroupRole.label(picked[c.id] ?: GroupRole.MEMBER)
                    row.roleChip.setOnClickListener { pickCreateRole(c) }
                }
                row.root.setOnClickListener { togglePick(c) }
                row.check.setOnClickListener { togglePick(c) }
            } else {
                row.check.isVisible = false
                val member = members.firstOrNull { it.companionId == c.id }
                row.roleChip.isVisible = true
                row.roleChip.text = GroupRole.label(member?.role ?: GroupRole.MEMBER)
                row.hint.isVisible = true
                row.hint.text = "改作用 / 改立场 / 踢出"
                row.root.setOnClickListener { showMemberActions(c) }
                row.roleChip.setOnClickListener { showMemberActions(c) }
            }
            binding.memberList.addView(row.root)
        }
        if (shown.isEmpty()) {
            binding.emptyHint.isVisible = true
            binding.emptyHint.text = if (isCreate) {
                "还没有角色。先点「新建角色」，再回来选成员。"
            } else {
                "群里还没有成员"
            }
        }
        updateTitleHint()
        binding.btnSave.isEnabled = canSave()
        binding.btnSave.alpha = if (canSave()) 1f else 0.35f
    }

    private fun togglePick(c: CompanionEntity) {
        if (picked.containsKey(c.id)) {
            picked.remove(c.id)
        } else {
            // 默认：第一个勾选的当主持人，其余常驻；已勾选的可点角色标签单独改
            val hasHost = picked.values.any { it == GroupRole.HOST }
            picked[c.id] = if (hasHost) GroupRole.MEMBER else GroupRole.HOST
            if (picked.size > MAX_MEMBERS) {
                val first = picked.keys.first()
                picked.remove(first)
                Toast.makeText(this, "一个群最多 $MAX_MEMBERS 个角色", Toast.LENGTH_SHORT).show()
            }
        }
        render()
    }

    /** 建群时给已勾选成员挑角色：主持人 / 常驻 / 潜水 / 只读，只改 picked 不落库。 */
    private fun pickCreateRole(c: CompanionEntity) {
        if (!picked.containsKey(c.id)) return
        pendingRoleCompanionId = c.id
        startActivityForResult(
            GroupRolePickActivity.intent(this, c.name, picked[c.id] ?: GroupRole.MEMBER),
            REQ_PICK_ROLE,
        )
    }

    /** 群名默认值 = 成员名用「、」连接；用户自己改了就不再覆盖。 */
    private var nameTouched = false

    private fun updateTitleHint() {
        if (!isCreate) return
        val names = picked.keys.mapNotNull { id -> companions.firstOrNull { it.id == id }?.name }
        // 群名默认值 = 成员名用「、」连接，随勾选实时更新；用户手改过就不再覆盖
        if (!nameTouched) {
            binding.nameInput.setText(GroupStanceEditor.defaultGroupName(names))
            binding.nameInput.setSelection(binding.nameInput.text.length)
        }
        binding.pickCount.text = "已选 ${picked.size} / 最多 $MAX_MEMBERS"
    }

    private fun canSave(): Boolean = if (isCreate) {
        picked.size >= 2
    } else {
        members.size >= 2
    }

    private fun save() {
        val name = binding.nameInput.text.toString().trim()
        val topic = binding.topicInput.text.toString().trim()
        val setting = binding.settingInput.text.toString().trim()
        val rounds = binding.roundsSlider.value.toInt()
        lifecycleScope.launch {
            if (isCreate) {
                if (picked.size < 2) return@launch
                val ids = picked.keys.toList()
                val title = name.ifBlank {
                    GroupStanceEditor.defaultGroupName(ids.mapNotNull { id -> companions.firstOrNull { it.id == id }?.name })
                }
                val id = db.conversationDao().upsert(
                    ConversationEntity(
                        companionId = 0,
                        title = title,
                        type = ConversationEntity.TYPE_GROUP,
                        topic = topic,
                        setting = setting,
                        maxRounds = rounds.coerceIn(ConversationEntity.MIN_MAX_ROUNDS, ConversationEntity.MAX_ROUNDS_LIMIT),
                    ),
                )
                db.groupMemberDao().upsertAll(
                    ids.mapIndexed { index, companionId ->
                        val c = companions.firstOrNull { it.id == companionId }
                        GroupMemberEntity(
                            conversationId = id,
                            companionId = companionId,
                            role = picked[companionId] ?: GroupRole.MEMBER,
                            stance = GroupStanceEditor.stanceOrDefault("", c?.personalityJson ?: "{}"),
                            sortOrder = index,
                        )
                    },
                )
                rebuildAvatar(id)
                // 建好直接进群：用户多数时候只想围观，多一步「从列表点进去」都是摩擦
                startActivity(ChatActivity.intentGroup(this@GroupEditActivity, id))
                finish()
            } else {
                val conv = conversation ?: return@launch
                db.conversationDao().setTitle(conv.id, name.ifBlank { conv.title })
                db.conversationDao().setTopic(conv.id, topic)
                db.conversationDao().setMaxRounds(conv.id, rounds.coerceIn(ConversationEntity.MIN_MAX_ROUNDS, ConversationEntity.MAX_ROUNDS_LIMIT))
                db.conversationDao().setSetting(conv.id, setting)
                db.conversationDao().touch(conv.id)
                finish()
            }
        }
    }

    private suspend fun rebuildAvatar(id: Long) {
        val memberRows = db.groupMemberDao().getByConversation(id)
        val list = memberRows.mapNotNull { db.companionDao().getById(it.companionId) }
        val path = withContext(Dispatchers.IO) { GroupAvatar.rebuild(this@GroupEditActivity, id, list) }
        if (path != null) db.conversationDao().setAvatarPath(id, path)
    }

    // ---------- 成员管理（编辑模式） ----------

    private fun showMemberActions(c: CompanionEntity) {
        val member = members.firstOrNull { it.companionId == c.id } ?: return
        val labels = listOf(
            "改成${GroupRole.label(if (member.role == GroupRole.HOST) GroupRole.MEMBER else GroupRole.HOST)}",
            "成群里的作用…",
            "改立位卡",
            "踢出群",
        )
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(c.name)
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    0 -> lifecycleScope.launch {
                        val next = if (member.role == GroupRole.HOST) GroupRole.MEMBER else GroupRole.HOST
                        db.groupMemberDao().updateRole(conversationId, c.id, next)
                        reloadMembers()
                    }
                    1 -> pickRole(c)
                    2 -> editStance(c)
                    3 -> confirmKick(c)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickRole(c: CompanionEntity) {
        val member = members.firstOrNull { it.companionId == c.id } ?: return
        pendingRoleCompanionId = c.id
        startActivityForResult(
            GroupRolePickActivity.intent(this, c.name, member.role),
            REQ_PICK_ROLE,
        )
    }

    /** 立位卡编辑：一句话「我在群里坚持什么、跟谁不对付」。空着就按人格标签自动生成。 */
    private fun editStance(c: CompanionEntity) {
        val member = members.firstOrNull { it.companionId == c.id } ?: return
        val input = android.widget.EditText(this).apply {
            setText(member.stance)
            hint = GroupStanceEditor.stanceOrDefault("", c.personalityJson)
            background = ContextCompat.getDrawable(context, R.drawable.bg_field)
            setPadding(24, 24, 24, 24)
            gravity = Gravity.TOP or Gravity.START
            minLines = 2
            maxLines = 4
            textSize = 14f
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(4))
        }
        box.addView(
            TextView(this).apply {
                text = "例：我负责挑刺，不轻易同意别人。每轮都会注入，决定这个人在群里有没有存在感。"
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.qq_muted))
                setPadding(0, 0, 0, dp(8))
            },
        )
        box.addView(input)
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("${c.name} 的立位卡")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                lifecycleScope.launch {
                    db.groupMemberDao().updateStance(conversationId, c.id, input.text.toString().trim())
                    reloadMembers()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmKick(c: CompanionEntity) {
        // 至少保留 2 名成员（含人类），否则不允许踢
        if (members.size <= 2) {
            Toast.makeText(this, "群里至少要留 2 个角色，不能再少了", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("把「${c.name}」踢出群？")
            .setMessage("历史消息会保留（名字按当时的快照显示），这个人之后的发言里不会再出现。")
            .setPositiveButton("踢出") { _, _ ->
                lifecycleScope.launch {
                    db.groupMemberDao().remove(conversationId, c.id)
                    reloadMembers()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun invite() {
        val inGroup = members.map { it.companionId }.toSet()
        val available = companions.filter { it.id !in inGroup }
        if (available.isEmpty() || members.size >= MAX_MEMBERS) {
            Toast.makeText(this, "没有可以邀请的角色了", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = available.map { "${it.name}  ·  ${GroupStanceEditor.groupRoleHint(it)}" }.toTypedArray()
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("邀请谁进群")
            .setItems(labels) { _, which ->
                val c = available[which]
                lifecycleScope.launch {
                    db.groupMemberDao().upsert(
                        GroupMemberEntity(
                            conversationId = conversationId,
                            companionId = c.id,
                            role = GroupRole.MEMBER,
                            stance = GroupStanceEditor.stanceOrDefault("", c.personalityJson),
                            sortOrder = members.size,
                        ),
                    )
                    reloadMembers()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun reloadMembers() {
        lifecycleScope.launch {
            members = db.groupMemberDao().getByConversation(conversationId)
            rebuildAvatar(conversationId)
            render()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_CONVERSATION_ID = "conversation_id"
        private const val REQ_NEW_COMPANION = 1001
        private const val REQ_PICK_ROLE = 1002

        /** 一个群最多 4 个角色（加上用户刚好 4 格头像，再多也拼不下）。 */
        const val MAX_MEMBERS = 4

        /** 新建群聊。 */
        fun intentCreate(context: Context): Intent = Intent(context, GroupEditActivity::class.java)

        /** 群设置。 */
        fun intent(context: Context, conversationId: Long): Intent =
            Intent(context, GroupEditActivity::class.java).putExtra(EXTRA_CONVERSATION_ID, conversationId)


    }
}
