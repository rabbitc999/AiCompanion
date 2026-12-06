package com.rabbitc.aicompanion.ui.soul

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.databinding.ItemInsightBinding

/** 画像洞察列表。每条都带可信度、依据消息数与可追溯的证据入口。 */
class SoulAdapter(
    private val onEvidence: (SoulInsightEntity) -> Unit,
    private val onHistory: (SoulInsightEntity) -> Unit,
    private val onEdit: (SoulInsightEntity) -> Unit,
    private val onToggle: (SoulInsightEntity) -> Unit,
    private val onInaccurate: (SoulInsightEntity) -> Unit,
    private val onDelete: (SoulInsightEntity) -> Unit,
) : ListAdapter<SoulInsightEntity, SoulAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemInsightBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemInsightBinding) : RecyclerView.ViewHolder(b.root) {
        @SuppressLint("SetTextI18n")
        fun bind(item: SoulInsightEntity) {
            b.dimension.text = item.dimension
            b.description.text = item.description
            b.meta.text = "可信度 ${(item.confidence * 100).toInt()}% · " +
                "依据 ${item.evidenceCount} 条消息"
            b.disabledTag.isVisible = !item.enabled
            b.btnToggle.text = if (item.enabled) "停用" else "启用"

            b.btnEvidence.setOnClickListener { onEvidence(item) }
            b.btnHistory.setOnClickListener { onHistory(item) }
            b.btnEditDesc.setOnClickListener { onEdit(item) }
            b.btnToggle.setOnClickListener { onToggle(item) }
            b.btnInaccurate.setOnClickListener { onInaccurate(item) }
            b.btnDelete.setOnClickListener { onDelete(item) }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<SoulInsightEntity>() {
            override fun areItemsTheSame(oldItem: SoulInsightEntity, newItem: SoulInsightEntity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: SoulInsightEntity, newItem: SoulInsightEntity) =
                oldItem == newItem
        }
    }
}
