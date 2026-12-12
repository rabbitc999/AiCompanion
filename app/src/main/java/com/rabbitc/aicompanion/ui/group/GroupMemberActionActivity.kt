package com.rabbitc.aicompanion.ui.group

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityGroupMemberActionBinding
import com.rabbitc.aicompanion.databinding.ItemRoleOptionBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 群成员设置页：把原来弹窗里的操作合并成一页。
 *
 * - 「在群里的作用」内联成设置卡，点选即改，不再跳独立选作用页；
 * - 立位卡直接内联编辑，文本改动自动保存（不留保存按钮）；
 * - 踢出群是底部独立红字按钮，带二次确认；少于 2 人时置灰。
 *
 * 两种模式：
 * - 编辑模式（conversationId > 0）：成员已落库，改动直接写库；
 * - 草稿模式（[draftMode]，建群时成员还没落库）：role / stance 从 intent 带入，
 *   改动只更新内存并回传，踢出卡隐藏——由建群页在保存时一并落库。
 *
 * 任何改动都回传 RESULT_OK；草稿模式额外带回最新 role + stance。
 */
class GroupMemberActionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupMemberActionBinding
    private lateinit var db: AppDatabase

    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val memberName: String by lazy { intent.getStringExtra(EXTRA_NAME).orEmpty() }
    private val memberCount: Int by lazy { intent.getIntExtra(EXTRA_MEMBER_COUNT, 0) }
    /** 建群草稿：成员还没进群，role / stance 走 intent 往返，不落库。 */
    private val draftMode: Boolean by lazy { intent.getBooleanExtra(EXTRA_DRAFT, false) }
    private val draftRole: String by lazy { intent.getStringExtra(EXTRA_ROLE).orEmpty() }
    private val draftStance: String by lazy { intent.getStringExtra(EXTRA_STANCE).orEmpty() }

    private var currentRole: String = GroupRole.MEMBER
    private var lastSavedStance = ""

    /** 加载时 setText 也会触发监听，先屏蔽掉这一次，否则刚进页就回传。 */
    private var loading = true
    private var saveJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityGroupMemberActionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)
        MetroInsets.padHead(binding.headBar)

        binding.headTitle.text = memberName.ifBlank { "成员设置" }
        binding.btnBack.setOnClickListener { finish() }
        binding.stanceInput.doAfterTextChanged { text ->
            if (loading) return@doAfterTextChanged
            saveJob?.cancel()
            saveJob = lifecycleScope.launch {
                // 停手 400ms 再保存：打字过程不每字符写一次，但退出前会在 onPause 补写
                delay(400L)
                persistStance(text?.toString().orEmpty())
            }
        }
        // 建群时没有「踢出」概念（成员还没进群），整张危险操作卡隐藏
        binding.cardKick.isVisible = !draftMode
        binding.btnKick.isEnabled = memberCount > 2
        binding.btnKick.alpha = if (memberCount > 2) 1f else 0.35f
        binding.btnKick.setOnClickListener { confirmKick() }

        lifecycleScope.launch { load() }
    }

    private suspend fun load() {
        // companion 已存在于库里（只是草稿模式还没加进这个群），人格标签用来算立位卡兜底提示
        val companion = withContext(Dispatchers.IO) { db.companionDao().getById(companionId) }
        val hint = GroupStanceEditor.stanceOrDefault("", companion?.personalityJson ?: "{}")
        if (draftMode) {
            currentRole = draftRole.ifBlank { GroupRole.MEMBER }
            lastSavedStance = draftStance
            binding.stanceInput.hint = hint
            binding.stanceInput.setText(draftStance)
            loading = false
            render()
            return
        }
        val member = withContext(Dispatchers.IO) {
            db.groupMemberDao().find(conversationId, companionId)
        } ?: run { finish(); return }
        currentRole = member.role
        lastSavedStance = member.stance
        binding.stanceInput.hint = hint
        binding.stanceInput.setText(member.stance)
        loading = false
        render()
    }

    /** 立位卡自动保存：只在内容真变了时处理，并通知上一页刷新。草稿模式不写库，只回传。 */
    private suspend fun persistStance(raw: String) {
        val text = raw.trim()
        if (text == lastSavedStance) return
        if (!draftMode) {
            withContext(Dispatchers.IO) {
                db.groupMemberDao().updateStance(conversationId, companionId, text)
            }
        }
        lastSavedStance = text
        markChanged()
    }

    private fun render() {
        binding.roleList.removeAllViews()
        GroupRoleOptions.all.forEach { role ->
            val row = ItemRoleOptionBinding.inflate(layoutInflater, binding.roleList, false)
            row.radioSwitch.isChecked = role == currentRole
            row.optionText.text = GroupRoleOptions.fullLabel(role)
            row.root.setOnClickListener {
                if (role == currentRole) return@setOnClickListener
                if (draftMode) {
                    currentRole = role
                    render()
                    markChanged()
                } else {
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            db.groupMemberDao().updateRole(conversationId, companionId, role)
                        }
                        currentRole = role
                        render()
                        setResult(Activity.RESULT_OK)
                    }
                }
            }
            binding.roleList.addView(row.root)
        }
    }

    /** 草稿模式把最新 role + stance 一起回传；编辑模式沿用原来「只回传 OK」。 */
    private fun markChanged() {
        if (draftMode) {
            setResult(Activity.RESULT_OK, Intent()
                .putExtra(EXTRA_RESULT_ROLE, currentRole)
                .putExtra(EXTRA_RESULT_STANCE, lastSavedStance))
        } else {
            setResult(Activity.RESULT_OK)
        }
    }

    /** 退出前把还没到 400ms 的改动补写掉，避免「刚打完就返回」丢字。 */
    override fun onPause() {
        saveJob?.cancel()
        if (!loading) {
            lifecycleScope.launch { persistStance(binding.stanceInput.text?.toString().orEmpty()) }
        }
        super.onPause()
    }

    private fun confirmKick() {
        if (memberCount <= 2) {
            Toast.makeText(this, "群里至少要留 2 个角色，不能再少了", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("把「$memberName」踢出群？")
            .setMessage("历史消息会保留（名字按当时的快照显示），这个人之后的发言里不会再出现。")
            .setPositiveButton("踢出") { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        db.groupMemberDao().remove(conversationId, companionId)
                    }
                    setResult(Activity.RESULT_OK)
                    finish()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    companion object {
        private const val EXTRA_CONVERSATION_ID = "conversation_id"
        private const val EXTRA_COMPANION_ID = "companion_id"
        private const val EXTRA_NAME = "companion_name"
        private const val EXTRA_MEMBER_COUNT = "member_count"
        private const val EXTRA_DRAFT = "draft_mode"
        private const val EXTRA_ROLE = "draft_role"
        private const val EXTRA_STANCE = "draft_stance"
        private const val EXTRA_RESULT_ROLE = "result_role"
        private const val EXTRA_RESULT_STANCE = "result_stance"

        /** 编辑已入群成员：改动直接落库。 */
        fun intent(
            context: Context,
            conversationId: Long,
            companionId: Long,
            memberName: String,
            memberCount: Int,
        ): Intent = Intent(context, GroupMemberActionActivity::class.java)
            .putExtra(EXTRA_CONVERSATION_ID, conversationId)
            .putExtra(EXTRA_COMPANION_ID, companionId)
            .putExtra(EXTRA_NAME, memberName)
            .putExtra(EXTRA_MEMBER_COUNT, memberCount)

        /** 建群草稿：带当前 role / stance 进页，改动回传由建群页落库。 */
        fun intentDraft(
            context: Context,
            companionId: Long,
            memberName: String,
            role: String,
            stance: String,
        ): Intent = Intent(context, GroupMemberActionActivity::class.java)
            .putExtra(EXTRA_DRAFT, true)
            .putExtra(EXTRA_COMPANION_ID, companionId)
            .putExtra(EXTRA_NAME, memberName)
            .putExtra(EXTRA_ROLE, role)
            .putExtra(EXTRA_STANCE, stance)

        /** 草稿模式回传：role + stance；取消或编辑模式返回 null。 */
        fun pickedDraft(resultCode: Int, data: Intent?): Pair<String, String>? {
            if (resultCode != Activity.RESULT_OK || data == null) return null
            val role = data.getStringExtra(EXTRA_RESULT_ROLE) ?: return null
            val stance = data.getStringExtra(EXTRA_RESULT_STANCE) ?: return null
            return role to stance
        }
    }
}
