package com.rabbitc.aicompanion.ui.memory

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.databinding.DialogMemoryEditBinding
import com.rabbitc.aicompanion.databinding.FragmentMemoryBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 记忆页：按角色隔离，分「长期记忆 / 待确认 / 已停用」三档，
 * 长期记忆默认需要用户确认后才进入 AI 上下文。
 */
class MemoryFragment : Fragment() {

    private var _binding: FragmentMemoryBinding? = null
    private val binding get() = _binding!!

    private val vm: MemoryViewModel by viewModels { MemoryViewModel.factory(requireContext()) }
    private val adapter = MemoryAdapter(
        onConfirm = { vm.confirm(it) },
        onDisable = { vm.setEnabled(it, false) },
        onEnable = { vm.setEnabled(it, true) },
        onEdit = { showEditDialog(it) },
        onDelete = { vm.delete(it) },
    )

    private var memories: List<MemoryEntity> = emptyList()
    private var tab = MemoryViewModel.TAB_ENABLED
    private var selectedCompanion = 0L
    private var autoLearn = true

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMemoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { goBack() }
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter

        listOf("长期记忆", "待确认", "已停用").forEach { binding.tabs.addTab(binding.tabs.newTab().setText(it)) }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                tab = t.position
                render()
            }

            override fun onTabUnselected(t: TabLayout.Tab) = Unit
            override fun onTabReselected(t: TabLayout.Tab) = Unit
        })

        binding.autoLearnSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != autoLearn) vm.setAutoLearn(checked)
        }

        observe()
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.companions.collect { list ->
                        renderCompanionChips(list.map { it.id to it.name })
                    }
                }
                launch {
                    vm.memories.collect {
                        memories = it
                        render()
                    }
                }
                launch {
                    vm.autoLearn.collect {
                        autoLearn = it
                        binding.autoLearnSwitch.isChecked = it
                    }
                }
                launch {
                    vm.selectedId.collect { selectedCompanion = it }
                }
            }
        }
    }

    private fun renderCompanionChips(items: List<Pair<Long, String>>) {
        val group: ChipGroup = binding.companionGroup
        group.removeAllViews()
        // 一个角色都没有时，筛选行和它下面的分割线都不该出现
        binding.chipDivider.isVisible = items.isNotEmpty()
        items.forEach { (id, name) ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = name
            chip.isChecked = id == selectedCompanion
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                vm.selectCompanion(id)
            }
            group.addView(chip)
        }
        group.isVisible = items.isNotEmpty()
    }

    private fun render() {
        val shown = MemoryViewModel.filter(memories, tab)
        adapter.submitList(shown)

        binding.emptyHint.isVisible = shown.isEmpty()
        binding.emptyHint.text = when (tab) {
            MemoryViewModel.TAB_PENDING -> "暂无待确认记忆。聊天后 AI 会提取候选记忆，或长按消息「标记记忆」。"
            MemoryViewModel.TAB_ENABLED -> "暂无启用的长期记忆。在「待确认」中确认后才会进入 AI 上下文。"
            else -> "暂无已停用记忆。"
        }

        val counts = intArrayOf(
            MemoryViewModel.filter(memories, MemoryViewModel.TAB_ENABLED).size,
            MemoryViewModel.filter(memories, MemoryViewModel.TAB_PENDING).size,
            MemoryViewModel.filter(memories, MemoryViewModel.TAB_DISABLED).size,
        )
        val titles = listOf("长期记忆", "待确认", "已停用")
        counts.forEachIndexed { index, count ->
            binding.tabs.getTabAt(index)?.text = "${titles[index]}($count)"
        }
    }

    private fun showEditDialog(item: MemoryEntity) {
        val d = DialogMemoryEditBinding.inflate(layoutInflater)
        d.contentInput.setText(item.content)

        var category = item.category
        val group: ChipGroup = d.categoryGroup
        MemoryViewModel.CATEGORIES.forEach { option ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = option
            chip.isChecked = option == category
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                category = option
            }
            group.addView(chip)
        }

        val dialog = MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("编辑记忆")
            .setView(d.root)
            .setPositiveButton("保存") { _, _ ->
                vm.edit(item, d.contentInput.text.toString().trim(), category)
            }
            .setNegativeButton("取消", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(Dialog.BUTTON_POSITIVE)?.isEnabled = d.contentInput.text.isNotBlank()
        }
        dialog.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.list.adapter = null
        _binding = null
    }

    /**
     * 返回上一页。
     *
     * 两种进入方式必须区分开：
     * - 从底栏进来 → 回退栈里有上一页，`navigateUp()` 正常后退；
     * - **从聊天页进来** → `MainActivity` 被 `REORDER_TO_FRONT` 提到聊天页之上，
     *   这时「返回」的语义是**离开这一层回到聊天**，而不是在主页内部后退。
     *
     * 判据不能用「回退栈空不空」：`consumeNavTarget()` 走的是 `navigate()`，会压栈，
     * 从聊天页进来时回退栈其实**不空**（踩过这个坑）。用 `MainActivity` 记住的来源判断才准。
     */
    private fun goBack() {
        val activity = requireActivity() as? com.rabbitc.aicompanion.MainActivity
        if (activity != null && activity.isOpenedFromOutside) {
            // 从聊天页跳来的：结束整层，直接露出下面的聊天页
            activity.finish()
            return
        }
        val nav = runCatching { findNavController() }.getOrNull()
        if (nav != null && nav.navigateUp()) return
        activity?.finish()
    }
}
