package com.rabbitc.aicompanion.ui.chat

import android.view.View
import androidx.core.view.isVisible
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.databinding.ForwardChatCardBinding

/**
 * 把转发快照画进聊天气泡里的卡片。
 *
 * 只负责转发卡片的文字和点击；气泡左右 / 多选勾选由 adapter 管。
 */
object ForwardCardBinder {
    /**
     * 把数据绑定到视图或控件。
     *
     * @param card card
     * @param snapshot snapshot
     * @param onClick onClick
     * @param selectable selectable
     * @param onToggleSelect onToggleSelect
     */
    fun bind(
        card: ForwardChatCardBinding,
        snapshot: ForwardSnapshot,
        onClick: () -> Unit,
        selectable: Boolean,
        onToggleSelect: () -> Unit,
    ) {
        card.root.isVisible = true
        card.forwardTitle.text = snapshot.title
        card.forwardPreview.text = snapshot.previewLines().joinToString("\n")
        card.forwardCount.text = "查看 ${snapshot.items.size} 条转发消息"
        card.root.setOnClickListener {
            if (selectable) onToggleSelect() else onClick()
        }
        card.root.setOnLongClickListener {
            if (selectable) onToggleSelect()
            true
        }
    }

    /**
     * 隐藏界面。
     *
     * @param card card
     */
    fun hide(card: ForwardChatCardBinding) {
        card.root.isVisible = false
        card.root.setOnClickListener(null)
        card.root.setOnLongClickListener(null)
    }
}
