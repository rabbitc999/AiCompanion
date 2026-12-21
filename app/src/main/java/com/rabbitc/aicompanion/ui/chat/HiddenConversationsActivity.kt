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
 * 隐藏会话聚合页。
 *
 * 原来点消息页底部「隐藏会话」是居中 Dialog 列选项：会话一多就挤成一屏小字，
 * 也看不到头像和未读。现在独立成页：一屏列全被收起的会话，带头像、摘要和未读数。
 * 点一条直接进聊天、**不自动恢复**——像微信那样，进去聊完它仍留在隐藏列表，
 * 不主动移回桌面；聊完返回也回到本页（本页不 finish，留在聊天页下面的返回栈）。
 * 要恢复得长按选「恢复并打开」或右上角「…」的「全部恢复」——这两种主动恢复后
 * 才关掉本页、返回主页。隐藏不是删除，数据一直都在。
 */
class HiddenConversationsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHiddenConversationsBinding

    private val vm: ConversationsViewModel by viewModels { ConversationsViewModel.factory(this) }

    private var sessions: List<ConversationRow> = emptyList()

    private val adapter = HiddenConversationAdapter(
        onOpen = { row ->
            // 只进聊天，不恢复、本页不 finish：聊完返回回到隐藏列表，会话也不主动移回桌面（微信行为）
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
                        // 主动恢复才关掉本页，返回回主页（这条会话已不在隐藏列表里了）
                        open(row, finishSelf = true)
                    },
                ),
            )
        },
    )

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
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

    /**
     * restoreAll相关处理。
     */
    private fun restoreAll() {
        if (sessions.isEmpty()) return
        vm.setHidden(ConversationRow.Hidden(sessions), false)
    }

    /**
     * @param finishSelf 主动恢复时才 true（返回应回主页）；普通进聊天保持 false，
   返回栈留着本页，聊完按返回自然回到隐藏列表。
     */
    private fun open(row: ConversationRow, finishSelf: Boolean = false) {
        when (row) {
            is ConversationRow.Single -> startActivity(ChatActivity.intent(this, row.row.companionId))
            is ConversationRow.Hidden -> Unit
        }
        if (finishSelf) finish()
    }

    companion object {
        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent = Intent(context, HiddenConversationsActivity::class.java)
    }
}
