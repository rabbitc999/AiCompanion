package com.rabbitc.aicompanion.ui.soul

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
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.databinding.DialogTextEditBinding
import com.rabbitc.aicompanion.databinding.FragmentSoulBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 灵魂画像页。洞察一律标注可信度与依据条数，可查看证据消息、历史版本，
 * 并可修改描述 / 标记不准确 / 停用 / 删除；分析开关关闭后不再产生新画像。
 */
class SoulFragment : Fragment() {

    private var _binding: FragmentSoulBinding? = null
    private val binding get() = _binding!!

    private val vm: SoulViewModel by viewModels { SoulViewModel.factory(requireContext()) }
    private val adapter = SoulAdapter(
        onEvidence = { vm.showEvidence(it) },
        onHistory = { vm.showHistory(it) },
        onEdit = { showEditDialog(it) },
        onToggle = { vm.setEnabled(it, !it.enabled) },
        onInaccurate = { vm.markInaccurate(it) },
        onDelete = { confirmDelete(it) },
    )

    private var insights: List<SoulInsightEntity> = emptyList()
    private var selectedCompanion = 0L
    private var soulEnabled = true
    private var historyShown = false
    private var evidenceShown = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSoulBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { goBack() }
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter

        binding.btnAnalyze.setOnClickListener { vm.analyze() }
        binding.soulSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != soulEnabled) vm.setSoulEnabled(checked)
        }

        observe()
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.companions.collect { renderCompanionChips(it.map { c -> c.id to c.name }) } }
                launch {
                    vm.selectedId.collect { selectedCompanion = it }
                }
                launch {
                    vm.insights.collect {
                        insights = it
                        adapter.submitList(it)
                        binding.emptyHint.isVisible = it.isEmpty()
                    }
                }
                launch {
                    vm.soulEnabled.collect {
                        soulEnabled = it
                        binding.soulSwitch.isChecked = it
                    }
                }
                launch {
                    vm.analyzing.collect {
                        binding.btnAnalyze.isEnabled = !it
                        binding.btnAnalyze.text = if (it) "分析中…" else "立即分析"
                    }
                }
                launch {
                    vm.lastResult.collect {
                        binding.resultText.isVisible = it.isNotEmpty()
                        binding.resultText.text = it
                    }
                }
                launch { vm.history.collect { showHistoryDialog(it) } }
                launch { vm.evidence.collect { showEvidenceDialog(it) } }
            }
        }
    }

    private fun renderCompanionChips(items: List<Pair<Long, String>>) {
        val group: ChipGroup = binding.companionGroup
        group.removeAllViews()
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

    private fun showHistoryDialog(state: SoulViewModel.HistoryState) {
        val insight = state.insight
        if (insight == null) {
            historyShown = false
            return
        }
        if (historyShown) return
        historyShown = true
        val text = if (state.history.isEmpty()) {
            "暂无历史版本"
        } else {
            state.history.joinToString("\n\n") {
                "v${it.version} · ${(it.confidence * 100).toInt()}%\n${it.description}"
            }
        }
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("「${insight.dimension}」历史版本")
            .setMessage(text)
            .setPositiveButton("关闭") { _, _ -> vm.closeHistory() }
            .setOnDismissListener { vm.closeHistory() }
            .show()
    }

    private fun showEvidenceDialog(state: SoulViewModel.EvidenceState) {
        if (state.messages.isEmpty()) {
            evidenceShown = false
            return
        }
        if (evidenceShown) return
        evidenceShown = true
        val text = state.messages.joinToString("\n\n") { m ->
            "${if (m.role == "user") "用户" else "角色"}：${m.content.take(120)}"
        }
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("证据消息")
            .setMessage(text)
            .setPositiveButton("关闭") { _, _ -> vm.closeEvidence() }
            .setOnDismissListener { vm.closeEvidence() }
            .show()
    }

    private fun showEditDialog(item: SoulInsightEntity) {
        val d = DialogTextEditBinding.inflate(layoutInflater)
        d.textInput.setText(item.description)
        val dialog = MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("修改「${item.dimension}」描述")
            .setView(d.root)
            .setPositiveButton("保存") { _, _ ->
                vm.editDescription(item, d.textInput.text.toString().trim())
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(Dialog.BUTTON_POSITIVE)?.isEnabled = d.textInput.text.isNotBlank()
        }
        dialog.show()
    }

    private fun confirmDelete(item: SoulInsightEntity) {
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("删除「${item.dimension}」洞察？")
            .setMessage("历史版本会一并删除，重新分析后会生成新的洞察。")
            .setPositiveButton("删除") { _, _ -> vm.delete(item) }
            .setNegativeButton("取消", null)
            .show()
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
