package com.rabbitc.aicompanion.ui.provider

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
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.databinding.FragmentProvidersBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * AI 服务页。预设服务商仍可全字段改写为自定义服务；
 * API Key 交由 ViewModel 走 Android Keystore 加密后只存引用。
 */
class ProvidersFragment : Fragment() {

    private var _binding: FragmentProvidersBinding? = null
    private val binding get() = _binding!!

    private val vm: ProvidersViewModel by viewModels { ProvidersViewModel.factory(requireContext()) }
    private val adapter = ProviderAdapter(
        onDefault = { vm.setDefault(it.id) },
        onTest = { vm.testConnection(it) },
        onEdit = { openEditor(it) },
        onDelete = { confirmDelete(it) },
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentProvidersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        MetroInsets.padHead(binding.headBar)
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        binding.btnAdd.setOnClickListener { openEditor(null) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.providers.collect {
                        adapter.submitList(it)
                        binding.emptyHint.isVisible = it.isEmpty()
                    }
                }
                launch {
                    vm.test.collect {
                        binding.testResult.isVisible = it.running || it.result.isNotEmpty()
                        binding.testResult.text = if (it.running) "正在测试连接…" else it.result
                        val color = when {
                            it.running -> R.color.qq_muted
                            it.ok -> R.color.qq_success
                            else -> R.color.qq_danger
                        }
                        binding.testResult.setTextColor(requireContext().getColor(color))
                    }
                }
            }
        }
    }

    private fun confirmDelete(item: AiProviderEntity) {
        MaterialAlertDialogBuilder(requireContext(), R.style.Theme_Companion_Dialog)
            .setTitle("删除「${item.name}」？")
            .setMessage("该服务的 API Key 会一并从系统安全存储中清除。")
            .setPositiveButton("删除") { _, _ -> vm.delete(item) }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 编辑（整页 Activity） ----------

    private fun openEditor(existing: AiProviderEntity?) {
        startActivity(ProviderEditActivity.intent(requireContext(), existing?.id ?: 0L))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.list.adapter = null
        _binding = null
    }
}
