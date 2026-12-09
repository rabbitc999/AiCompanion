package com.rabbitc.aicompanion.ui.chat

import android.view.View
import androidx.core.view.isVisible
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.databinding.ForwardChatCardBinding

/**
 * 把转发快照画进聊天气泡里的卡片。
 *
 * 单聊 / 群聊两个适配器共用：只负责卡片的文字和点击，气泡左右 / 多选勾选由各自的 adapter 管。
 */
object ForwardCardBinder {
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

    fun hide(card: ForwardChatCardBinding) {
        card.root.isVisible = false
        card.root.setOnClickListener(null)
        card.root.setOnLongClickListener(null)
    }
}
