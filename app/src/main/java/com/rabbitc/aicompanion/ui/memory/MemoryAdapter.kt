package com.rabbitc.aicompanion.ui.memory

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.databinding.ItemMemoryBinding

/** 长期记忆列表：待确认显示「确认启用」，启用中显示「停用」，已停用显示「启用」。 */
class MemoryAdapter(
    private val onConfirm: (MemoryEntity) -> Unit,
    private val onDisable: (MemoryEntity) -> Unit,
    private val onEnable: (MemoryEntity) -> Unit,
    private val onEdit: (MemoryEntity) -> Unit,
    private val onDelete: (MemoryEntity) -> Unit,
) : ListAdapter<MemoryEntity, MemoryAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemMemoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemMemoryBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: MemoryEntity) {
            b.content.text = item.content
            b.meta.text = "[${item.category}] 可信度 ${(item.confidence * 100).toInt()}%"

            when {
                !item.confirmed -> {
                    b.btnToggle.text = "确认启用"
                    b.btnToggle.setOnClickListener { onConfirm(item) }
                }
                item.enabled -> {
                    b.btnToggle.text = "停用"
                    b.btnToggle.setOnClickListener { onDisable(item) }
                }
                else -> {
                    b.btnToggle.text = "启用"
                    b.btnToggle.setOnClickListener { onEnable(item) }
                }
            }

            b.btnEdit.setOnClickListener { onEdit(item) }
            b.btnDelete.setOnClickListener { onDelete(item) }

            b.source.isVisible = item.sourceMessageId > 0
            if (item.sourceMessageId > 0) b.source.text = "来源消息 #${item.sourceMessageId}"
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<MemoryEntity>() {
            override fun areItemsTheSame(oldItem: MemoryEntity, newItem: MemoryEntity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: MemoryEntity, newItem: MemoryEntity) =
                oldItem == newItem
        }
    }
}
