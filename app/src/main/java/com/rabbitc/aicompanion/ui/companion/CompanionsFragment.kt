package com.rabbitc.aicompanion.ui.companion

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
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.databinding.FragmentCompanionsBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 角色页。列表与增删改在这里，创建 / 编辑跳转到整屏的 [CompanionEditActivity]。
 */
class CompanionsFragment : Fragment() {

    private var _binding: FragmentCompanionsBinding? = null
    private val binding get() = _binding!!

    private val vm: CompanionsViewModel by viewModels { CompanionsViewModel.factory(requireContext()) }
    private val adapter = CompanionAdapter(
        onCopy = { vm.copy(it) },
        onEdit = { openEditor(it.id) },
        onDelete = { confirmDelete(it) },
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentCompanionsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        MetroInsets.padHead(binding.headBar)
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        binding.btnAdd.setOnClickListener { openEditor(0L) }
        binding.btnCreateFirst.setOnClickListener { openEditor(0L) }
        binding.btnSampleCompanions.setOnClickListener { confirmAddSamples() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.companions.collect {
                    adapter.submitList(it)
                    binding.emptyBox.isVisible = it.isEmpty()
                }
            }
        }
    }

    /** 铺示例角色前先说清楚会加什么人，避免用户点完一脸问号。 */
    private fun confirmAddSamples() {
        val names = com.rabbitc.aicompanion.core.companion.SampleCompanions.all
            .joinToString("、") { it.name }
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("添加示例角色？")
            .setMessage(
                "会添加 6 个风格不一样的角色：\n\n$names\n\n" +
                    "每个人设都可以之后再改。重名会自动加序号，不会覆盖你已有的角色。",
            )
            .setPositiveButton("添加") { _, _ ->
                vm.addSamples { created ->
                    if (isAdded) {
                        android.widget.Toast.makeText(
                            requireContext(),
                            "已添加 ${created.size} 个角色",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun openEditor(companionId: Long) {
        startActivity(CompanionEditActivity.intent(requireContext(), companionId))
    }

    private fun confirmDelete(item: CompanionEntity) {
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("删除「${item.name}」？")
            .setMessage("该角色的长期记忆会一并删除，聊天记录与画像保留在本地但不再展示。")
            .setPositiveButton("删除") { _, _ -> vm.delete(item.id) }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.list.adapter = null
        _binding = null
    }
}
