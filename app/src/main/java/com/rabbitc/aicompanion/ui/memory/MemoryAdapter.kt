package com.rabbitc.aicompanion.ui.memory

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.databinding.ItemMemoryBinding

/** 长期记忆列表：普通模式保留原有操作，管理模式下变成可勾选列表，供批量启用 / 停用 / 删除。 */
class MemoryAdapter(
    private val onConfirm: (MemoryEntity) -> Unit,
    private val onDisable: (MemoryEntity) -> Unit,
    private val onEnable: (MemoryEntity) -> Unit,
    private val onEdit: (MemoryEntity) -> Unit,
    private val onDelete: (MemoryEntity) -> Unit,
) : ListAdapter<MemoryEntity, MemoryAdapter.VH>(DIFF) {

    var selectionMode = false
        private set

    private val selected = linkedSetOf<Long>()

    /** 勾选变化 / 模式切换时通知页面刷新底部操作栏。 */
    var onSelectionChanged: (() -> Unit)? = null

    fun setSelectionMode(enabled: Boolean) {
        if (selectionMode == enabled) return
        selectionMode = enabled
        if (!enabled) selected.clear()
        notifyDataSetChanged()
        onSelectionChanged?.invoke()
    }

    fun selectedIds(): List<Long> = selected.toList()

    fun toggle(item: MemoryEntity) {
        if (!selected.remove(item.id)) selected.add(item.id)
        val index = currentList.indexOfFirst { it.id == item.id }
        if (index >= 0) notifyItemChanged(index)
        onSelectionChanged?.invoke()
    }

    /** 全选当前筛选结果（可能跨多页）；页码只负责显示，不影响批量操作范围。 */
    fun selectAll(ids: Collection<Long>) {
        selected.addAll(ids)
        notifyDataSetChanged()
        onSelectionChanged?.invoke()
    }

    /** 搜索 / 切分页后，把已经不在列表里的勾选丢掉，避免批量操作误删看不见的条目。 */
    fun retainOnly(visibleIds: Collection<Long>) {
        if (selected.retainAll(visibleIds.toSet())) {
            notifyDataSetChanged()
            onSelectionChanged?.invoke()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemMemoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemMemoryBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: MemoryEntity) {
            b.content.text = item.content
            b.meta.text = "[${item.category}] 可信度 ${(item.confidence * 100).toInt()}%"

            b.selectionCheck.isVisible = selectionMode
            val checked = item.id in selected
            b.selectionBox.setBackgroundResource(
                if (checked) R.drawable.bg_check_on else R.drawable.bg_check_off,
            )
            b.selectionTick.isVisible = checked
            b.actionRow.isVisible = !selectionMode
            b.root.setOnClickListener { if (selectionMode) toggle(item) }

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
