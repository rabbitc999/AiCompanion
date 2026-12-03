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
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.ChatListRow
import com.rabbitc.aicompanion.databinding.FragmentConversationsBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import kotlinx.coroutines.launch

/**
 * 消息页（首页）：像 QQ 消息列表那样，一屏看到一个角色 + 最近一条消息 + 时间。
 * 点任意一行进入 [ChatActivity]。
 */
class ConversationListFragment : Fragment() {

    private var _binding: FragmentConversationsBinding? = null
    private val binding get() = _binding!!

    private val vm: ConversationsViewModel by viewModels { ConversationsViewModel.factory(requireContext()) }
    private val adapter = ConversationListAdapter { row -> openChat(row) }

    private var allRows: List<ChatListRow> = emptyList()
    private var query: String = ""

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentConversationsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        MetroInsets.padHead(binding.headBar)
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter

        binding.btnAdd.setOnClickListener {
            startActivity(CompanionEditActivity.intent(requireContext(), 0L))
        }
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

    private fun render() {
        val shown = if (query.isEmpty()) {
            allRows
        } else {
            allRows.filter { it.companionName.contains(query, ignoreCase = true) }
        }
        adapter.submitList(shown)
        binding.emptyHint.isVisible = shown.isEmpty()
        binding.emptyHint.text = if (allRows.isEmpty()) {
            "还没有角色。点右上角「＋」创建一个，就能开始聊天了。"
        } else {
            "没有找到「$query」"
        }
    }

    private fun openChat(row: ChatListRow) {
        startActivity(
            ChatActivity.intent(requireContext(), row.companionId, row.conversationId ?: 0L),
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.list.adapter = null
        _binding = null
    }

    companion object {
        @Suppress("unused")
        private const val TAG = "ConversationList"
    }
}
