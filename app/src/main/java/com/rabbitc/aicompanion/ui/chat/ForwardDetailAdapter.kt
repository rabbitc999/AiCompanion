package com.rabbitc.aicompanion.ui.chat

import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.forward.ForwardItem
import com.rabbitc.aicompanion.databinding.ItemForwardBubbleBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.AvatarPresets

/**
 * 转发详情的气泡列表。
 *
 * 只读展示快照：文字正文 + `[图片]` / `[文件]` 占位，不加载附件本体。
 * 方向按 [ForwardItem.mine] 切换：我的消息靠右（蓝气泡），对方靠左（白气泡 + 头像）。
 */
class ForwardDetailAdapter : ListAdapter<ForwardItem, ForwardDetailAdapter.VH>(DIFF) {

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return VH 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemForwardBubbleBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     */
    override fun onBindViewHolder(holder: VH, position: Int) {
        val previousAt = if (position > 0) getItem(position - 1).at else null
        holder.bind(getItem(position), previousAt)
    }

    /**
     * VH 类。
     */
    inner class VH(private val b: ItemForwardBubbleBinding) : RecyclerView.ViewHolder(b.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         * @param previousAt previousAt
         */
        fun bind(item: ForwardItem, previousAt: Long?) {
            val showTime = ChatTimeLabels.startsGroup(previousAt, item.at)
            b.timeHeader.isVisible = showTime
            if (showTime) b.timeHeader.text = ChatTimeLabels.label(item.at)

            b.bubble.text = item.displayText()
            b.bubble.setBackgroundResource(
                if (item.mine) R.drawable.bg_bubble_user else R.drawable.bg_bubble_ai,
            )
            b.bubble.setTextColor(
                ContextCompat.getColor(
                    b.root.context,
                    if (item.mine) R.color.white else R.color.qq_text,
                ),
            )

            b.senderName.isVisible = !item.mine && item.sender.isNotBlank()
            b.senderName.text = item.sender
            b.avatar.isVisible = !item.mine
            // 优先用快照里带的真实头像；没有再回落按名字稳定分配的预设头像
            val custom = AvatarLoader.customBitmap(item.avatarRef)
            if (custom != null) b.avatar.setImageBitmap(custom)
            else b.avatar.setImageResource(AvatarPresets.at(item.sender.hashCode()))

            // 我的消息整体靠右：容器 gravity=END，行内顺序改为「气泡 → 头像(隐藏)」
            b.row.gravity = if (item.mine) Gravity.END else Gravity.START
            b.bubbleContainer.gravity = if (item.mine) Gravity.END else Gravity.START
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<ForwardItem>() {
            // 同一会话里可能有多条内容一样、时间一样的消息（虽然少见），用位置无法区分；
            // 转发详情是一次性快照、不刷新，直接全量替换即可。
            /**
             * 判断两个条目是否为同一实体。
             * DiffUtil 用它决定移动还是刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
            override fun areItemsTheSame(oldItem: ForwardItem, newItem: ForwardItem) =
                oldItem === newItem

            /**
             * 判断同一实体的内容是否变化。
             * DiffUtil 用它决定是否触发局部刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             */
            override fun areContentsTheSame(oldItem: ForwardItem, newItem: ForwardItem) =
                oldItem == newItem
        }
    }
}
