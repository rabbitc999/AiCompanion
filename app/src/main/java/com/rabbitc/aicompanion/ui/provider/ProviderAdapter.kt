package com.rabbitc.aicompanion.ui.provider

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.databinding.ItemProviderBinding

/** AI 服务卡片列表。 */
class ProviderAdapter(
    private val onDefault: (AiProviderEntity) -> Unit,
    private val onTest: (AiProviderEntity) -> Unit,
    private val onEdit: (AiProviderEntity) -> Unit,
    private val onDelete: (AiProviderEntity) -> Unit,
) : ListAdapter<AiProviderEntity, ProviderAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemProviderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemProviderBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: AiProviderEntity) {
            b.name.text = item.name
            b.defaultTag.isVisible = item.isDefault
            b.model.text = "模型：${item.model}"
            b.baseUrl.text = item.baseUrl

            b.thinking.isVisible = item.thinkingMode != 0
            if (item.thinkingMode != 0) {
                b.thinking.text = if (item.thinkingMode == 1) "思考模式：关闭" else "思考模式：开启"
            }
            b.btnDefault.isVisible = !item.isDefault

            b.btnDefault.setOnClickListener { onDefault(item) }
            b.btnTest.setOnClickListener { onTest(item) }
            b.btnEdit.setOnClickListener { onEdit(item) }
            b.btnDelete.setOnClickListener { onDelete(item) }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<AiProviderEntity>() {
            override fun areItemsTheSame(oldItem: AiProviderEntity, newItem: AiProviderEntity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: AiProviderEntity, newItem: AiProviderEntity) =
                oldItem == newItem
        }
    }
}
