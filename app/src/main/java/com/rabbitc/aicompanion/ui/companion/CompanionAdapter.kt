package com.rabbitc.aicompanion.ui.companion

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.databinding.ItemCompanionBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader

/** 角色卡片列表：名称 + 关系阶段 + 前三个性格标签。 */
class CompanionAdapter(
    private val onCopy: (CompanionEntity) -> Unit,
    private val onEdit: (CompanionEntity) -> Unit,
    private val onDelete: (CompanionEntity) -> Unit,
) : ListAdapter<CompanionEntity, CompanionAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemCompanionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemCompanionBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: CompanionEntity) {
            val p = PromptAssembler.parsePersonality(item.personalityJson)
            val tags = (p.styles + p.dynamics).take(3).joinToString("、")
            AvatarLoader.bind(b.avatar, item.id, item.avatarUri)
            b.name.text = item.name
            // 卡片上显示「关系类型 · 档位 好感度」，和聊天页顶栏、关系页同一口径
        val profile = com.rabbitc.aicompanion.core.relation.RelationCodec
            .read(item.personalityJson)
            .let { read ->
                if (item.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    read
                } else {
                    com.rabbitc.aicompanion.core.relation.RelationCodec
                        .legacyStageFrom(item.relationshipStage)
                }
            }
        b.subtitle.text = profile.summary() + if (tags.isNotEmpty()) " · $tags" else ""
            b.btnCopy.setOnClickListener { onCopy(item) }
            b.btnEdit.setOnClickListener { onEdit(item) }
            b.btnDelete.setOnClickListener { onDelete(item) }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<CompanionEntity>() {
            override fun areItemsTheSame(oldItem: CompanionEntity, newItem: CompanionEntity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: CompanionEntity, newItem: CompanionEntity) =
                oldItem == newItem
        }
    }
}
