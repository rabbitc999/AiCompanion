package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityHiddenConversationsBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 隐藏会话聚合页（QQ「群助手」那种入口）。
 *
 * 原来点消息页底部「隐藏会话」是居中 Dialog 列选项：会话一多就挤成一屏小字，
 * 也看不到头像和未读。现在独立成页：一屏列全被收起的会话，带头像、摘要和未读数，
 * 点一条就恢复并直接进聊天；右上角「…」给「全部恢复」。隐藏不是删除，数据一直都在。
 */
class HiddenConversationsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHiddenConversationsBinding

    private val vm: ConversationsViewModel by viewModels { ConversationsViewModel.factory(this) }

    private var sessions: List<ConversationRow> = emptyList()

    private val adapter = HiddenConversationAdapter(
        onOpen = { row ->
            vm.setHidden(row, false)
            open(row)
        },
        onLongPress = { row, anchor ->
            ConversationActionPopup.show(
                this,
                binding.list,
                anchor,
                listOf(
                    ConversationActionPopup.Item("恢复并打开") {
                        vm.setHidden(row, false)
                        open(row)
                    },
                ),
            )
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityHiddenConversationsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnMore.setOnClickListener { showMoreMenu() }

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.list.itemAnimator = null

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.rows.collect { rows ->
                    if (rows == null) return@collect // 首帧 DB 还没查完，先别画空态
                    sessions = rows.filterIsInstance<ConversationRow.Hidden>()
                        .firstOrNull()
                        ?.sessions
                        ?.filter { it !is ConversationRow.Hidden }
                        ?: emptyList()
                    adapter.submitList(sessions)
                    binding.emptyHint.isVisible = sessions.isEmpty()
                }
            }
        }
    }

    /** 右上角「…」：只有一个破坏性较小的批量动作，复用会话行的深色浮层样式。 */
    private fun showMoreMenu() {
        if (sessions.isEmpty()) return
        ConversationActionPopup.show(
            this,
            binding.list,
            binding.btnMore,
            listOf(
                ConversationActionPopup.Item("全部恢复") { restoreAll() },
            ),
        )
    }

    private fun restoreAll() {
        if (sessions.isEmpty()) return
        vm.setHidden(ConversationRow.Hidden(sessions), false)
    }

    private fun open(row: ConversationRow) {
        when (row) {
            is ConversationRow.Single -> startActivity(ChatActivity.intent(this, row.row.companionId))
            is ConversationRow.Group -> startActivity(ChatActivity.intentGroup(this, row.row.conversationId))
            is ConversationRow.Hidden -> Unit
        }
        finish()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, HiddenConversationsActivity::class.java)
    }
}
