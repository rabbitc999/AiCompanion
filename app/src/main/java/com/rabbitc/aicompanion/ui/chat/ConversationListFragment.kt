package com.rabbitc.aicompanion.ui.chat

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.databinding.FragmentConversationsBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import com.rabbitc.aicompanion.ui.group.GroupEditActivity
import kotlinx.coroutines.launch

/**
 * 消息页（首页）：像 QQ 消息列表那样，一屏看到一个角色 / 一个群 + 最近一条消息 + 时间。
 * 点单聊行进 [ChatActivity]（单聊模式），点群聊行进 [ChatActivity.intentGroup]。
 */
class ConversationListFragment : Fragment() {

    private var _binding: FragmentConversationsBinding? = null
    private val binding get() = _binding!!

    private val vm: ConversationsViewModel by viewModels { ConversationsViewModel.factory(requireContext()) }
    private val adapter = ConversationListAdapter(
        onOpenSingle = { row -> openSingle(row) },
        onOpenGroup = { row ->
            startActivity(ChatActivity.intentGroup(requireContext(), row.conversationId))
        },
    )

    private var allRows: List<ConversationRow> = emptyList()
    private var query: String = ""

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentConversationsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        MetroInsets.padHead(binding.headBar)
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter

        binding.btnAdd.setOnClickListener { showAddMenu() }
        binding.searchInput.doAfterTextChanged {
            query = it?.toString()?.trim().orEmpty()
            render()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.rows.collect {
                    allRows = it
                    render()
                }
            }
        }
    }

    /** 右上角「＋」：新建角色 / 发起群聊。 */
    private fun showAddMenu() {
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("新建")
            .setItems(arrayOf("新建角色", "发起群聊")) { _, which ->
                when (which) {
                    0 -> startActivity(CompanionEditActivity.intent(requireContext(), 0L))
                    1 -> startActivity(GroupEditActivity.intentCreate(requireContext()))
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun render() {
        val shown = if (query.isEmpty()) {
            allRows
        } else {
            allRows.filter { row ->
                val name = when (row) {
                    is ConversationRow.Single -> row.row.companionName
                    is ConversationRow.Group -> row.row.title
                }
                name.contains(query, ignoreCase = true)
            }
        }
        adapter.submitList(shown)
        binding.emptyHint.isVisible = shown.isEmpty()
        binding.emptyHint.text = if (allRows.isEmpty()) {
            "还没有角色。点右上角「＋」创建一个，就能开始聊天了。"
        } else {
            "没有找到「$query」"
        }
    }

    private fun openSingle(row: com.rabbitc.aicompanion.core.data.db.ChatListRow) {
        startActivity(ChatActivity.intent(requireContext(), row.companionId, row.conversationId ?: 0L))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.list.adapter = null
        _binding = null
    }
}
