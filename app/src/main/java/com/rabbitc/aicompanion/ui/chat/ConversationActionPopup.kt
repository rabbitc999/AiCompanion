package com.rabbitc.aicompanion.ui.chat

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R

/**
 * 消息列表会话行的长按菜单：QQ 那种深色横条浮层，不是居中的 Dialog。
 *
 * 形态参考 QQ 长按会话：一行文字动作（置顶 / 隐藏会话）排在深色圆角卡片里，
 * 底部一个小三角指着被长按的那一行。优先弹在行上方（QQ 的规律），上方不够才翻到下方；
 * 三角跟着换边并转 180°，尖端始终对准行中心。菜单和行之间留 6dp，不盖住被长按的行。
 *
 * 和消息气泡的 [MessageActionPopup] 分开：那个是图标宫格、上下都可能弹；
 * 会话行只有两个纯文字动作，用横条更轻，也不会把侧滑按钮的语义混进来。
 * 两者现在都是同一套中性黑白配色，只是形态（横条 vs 宫格）不同。
 */
object ConversationActionPopup {

    /**
     * Item 类。
     */
    data class Item(val label: String, val action: () -> Unit)

    private const val ARROW_W_DP = 14
    private const val ARROW_H_DP = 7
    private const val EDGE_DP = 8
    private const val GAP_DP = 6
    private const val CELL_W_DP = 72
    private const val CARD_H_DP = 44

    /** [anchor] 是被长按的会话行，菜单贴着它弹；列表一滚就收起。 */
    fun show(activity: Activity, list: RecyclerView, anchor: View, items: List<Item>) {
        if (items.isEmpty()) return

        val density = activity.resources.displayMetrics.density
        /**
         * dp 转 px。
         * 布局代码里需按屏幕密度换算。
         *
         * @param value 值
         * @return Int 类型结果
         */
        fun dp(value: Int): Int = (value * density).toInt()

        val arrowW = dp(ARROW_W_DP)
        val arrowH = dp(ARROW_H_DP)
        val edge = dp(EDGE_DP)
        val gap = dp(GAP_DP)
        // 单元格按最长文案撑开：四个字的「取消置顶」和六个字的「恢复全部会话」用同一宽度，
        // 既不会折行，也不会让一行里几格宽窄不一。
        val minCellW = dp(CELL_W_DP)
        val cellW = items.maxOf { minCellW.coerceAtLeast((it.label.length * 15 * density).toInt() + dp(16)) }
        val width = cellW * items.size + dp(12)
        val cardH = dp(CARD_H_DP)
        val textColor = Color.WHITE
        lateinit var popup: PopupWindow

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(activity, R.drawable.bg_popup_dark)
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(width, cardH)
        }
        items.forEach { item ->
            card.addView(TextView(activity).apply {
                text = item.label
                textSize = 14f
                setTextColor(textColor)
                gravity = Gravity.CENTER
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(cellW, ViewGroup.LayoutParams.MATCH_PARENT)
                background = ContextCompat.getDrawable(activity, R.drawable.bg_icon_ripple)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    popup.dismiss()
                    item.action()
                }
            })
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(card)
        }
        root.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val popupHeight = cardH + arrowH
        val need = popupHeight + gap

        val anchorLoc = IntArray(2)
        anchor.getLocationInWindow(anchorLoc)
        val listLoc = IntArray(2)
        list.getLocationInWindow(listLoc)
        val roomAbove = anchorLoc[1] - listLoc[1]
        val roomBelow = listLoc[1] + list.height - (anchorLoc[1] + anchor.height)
        // QQ 优先往上弹；上方放不下才用下方
        val showBelow = roomAbove < need && roomBelow >= need

        val decor = activity.window.decorView
        val anchorCenter = anchorLoc[0] + anchor.width / 2f
        val maxLeft = (decor.width - width - edge).coerceAtLeast(edge)
        val left = (anchorCenter - width / 2f).toInt().coerceIn(edge, maxLeft)
        val xOff = left - anchorLoc[0]
        val arrowMargin = (anchorCenter - left - arrowW / 2f).toInt()
            .coerceIn(edge, width - arrowW - edge)

        val arrow = ImageView(activity).apply {
            setImageResource(R.drawable.ic_popup_arrow_dark)
            layoutParams = LinearLayout.LayoutParams(arrowW, arrowH).apply { marginStart = arrowMargin }
            contentDescription = null
        }
        if (showBelow) {
            root.addView(arrow, 0) // 尖朝上，对着行的底边
        } else {
            arrow.rotation = 180f // 尖朝下，对着行的顶边
            root.addView(arrow)
        }

        popup = PopupWindow(root, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = 8f * density
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        val onScroll = object : RecyclerView.OnScrollListener() {
            /**
             * 列表滚动时回调。
             * 用于判断是否滚动到底部加载下一页。
             *
             * @param recyclerView recyclerView
             * @param dx 水平位移
             * @param dy 垂直位移
             */
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                popup.dismiss()
            }
        }
        list.addOnScrollListener(onScroll)
        popup.setOnDismissListener { list.removeOnScrollListener(onScroll) }

        // yOff 相对 anchor 底边：下方 +gap；上方退掉行高和菜单高度，再留 gap
        val yOff = if (showBelow) gap else -(anchor.height + popupHeight + gap)
        popup.showAsDropDown(anchor, xOff, yOff)
    }
}
