package com.rabbitc.aicompanion.ui.provider

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.ai.AiProtocol
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.databinding.ItemProviderBinding

/** AI 服务卡片列表。 */
class ProviderAdapter(
    private val onDefault: (AiProviderEntity) -> Unit,
    private val onTest: (AiProviderEntity) -> Unit,
    private val onEdit: (AiProviderEntity) -> Unit,
    private val onDelete: (AiProviderEntity) -> Unit,
) : ListAdapter<AiProviderEntity, ProviderAdapter.VH>(DIFF) {

    /**
     * 正在测试的服务 id（0 = 没有）。
     *
     * 测试结果改成 Toast 之后，页面里没有常驻标签告诉用户「点了没反应」，
     * 所以把「测试中…」落在被点的那张卡片的按钮上——这也是唯一有位置感的反馈点。
     */
    var testingId: Long = 0L
        set(value) {
            if (field == value) return
            val old = field
            field = value
            // 只刷两张卡（上一次测试的、这一次测试的），不动整个列表
            for (i in 0 until itemCount) {
                val id = getItem(i).id
                if (id == old || id == value) notifyItemChanged(i)
            }
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemProviderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(private val b: ItemProviderBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: AiProviderEntity) {
            b.name.text = item.name
            b.defaultTag.isVisible = item.isDefault
            b.model.text = item.model
            b.baseUrl.text = item.baseUrl
            b.baseUrl.visibility = if (item.baseUrl.isEmpty()) View.GONE else View.VISIBLE

            b.thinking.isVisible = item.thinkingMode != 0
            if (item.thinkingMode != 0) {
                b.thinking.text = if (item.thinkingMode == 1) "思考模式：关闭" else "思考模式：开启"
            }
            b.btnDefault.isVisible = !item.isDefault

            val testing = item.id == testingId
            b.btnTest.text = if (testing) "测试中…" else "测试连接"
            b.btnTest.isEnabled = !testing

            b.btnDefault.setOnClickListener { onDefault(item) }
            b.btnTest.setOnClickListener { onTest(item) }
            b.btnEdit.setOnClickListener { onEdit(item) }
            b.btnDelete.setOnClickListener { onDelete(item) }
            if (item.protocol == AiProtocol.LOCAL_LLAMA) {
                b.btnEdit.visibility = View.GONE
                b.btnDelete.visibility = View.GONE
            }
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
