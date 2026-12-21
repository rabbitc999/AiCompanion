package com.rabbitc.aicompanion.ui.provider

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.ProviderCatalog
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.databinding.ItemProviderBinding

/** AI 服务卡片列表。 */
class ProviderAdapter(
    private val onDefault: (AiProviderEntity) -> Unit,
    private val onTest: (AiProviderEntity) -> Unit,
    private val onEdit: (AiProviderEntity) -> Unit,
    private val onDelete: (AiProviderEntity) -> Unit,
    private val onBalance: (AiProviderEntity) -> Unit = {},
    private val onRecharge: (AiProviderEntity) -> Unit = {},
) : ListAdapter<AiProviderEntity, ProviderAdapter.VH>(DIFF) {

    /** 卡片上的余额文案；null = 还没查到。 */
    var balances: Map<Long, String> = emptyMap()
        set(value) {
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    /** 正在查余额的服务 id，卡片上显示「查询中…」。 */
    var balanceLoading: Set<Long> = emptySet()
        set(value) {
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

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

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return VH 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemProviderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     */
    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    /**
     * VH 类。
     */
    inner class VH(private val b: ItemProviderBinding) : RecyclerView.ViewHolder(b.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         */
        fun bind(item: AiProviderEntity) {
            b.name.text = item.name
            b.defaultTag.isVisible = item.isDefault
            b.model.text = item.model
            b.baseUrl.text = item.baseUrl
            b.baseUrl.visibility = if (item.baseUrl.isEmpty()) View.GONE else View.VISIBLE

            b.balance.text = when {
                item.id in balanceLoading -> "余额：查询中…"
                balances[item.id] != null -> "余额：${balances[item.id]}"
                else -> "余额：未查询"
            }
            b.balance.setOnClickListener { onBalance(item) }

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

            // 自定义服务没有可信任的充值入口，直接不显示按钮
            val recharge = ProviderCatalog.find(item.name, item.baseUrl)?.rechargeUrl
            b.btnRecharge.isVisible = recharge != null
            if (recharge != null) b.btnRecharge.setOnClickListener { onRecharge(item) }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<AiProviderEntity>() {
            /**
             * 判断两个条目是否为同一实体。
             * DiffUtil 用它决定移动还是刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
            override fun areItemsTheSame(oldItem: AiProviderEntity, newItem: AiProviderEntity) =
                oldItem.id == newItem.id

            /**
             * 判断同一实体的内容是否变化。
             * DiffUtil 用它决定是否触发局部刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
            override fun areContentsTheSame(oldItem: AiProviderEntity, newItem: AiProviderEntity) =
                oldItem == newItem
        }
    }
}
