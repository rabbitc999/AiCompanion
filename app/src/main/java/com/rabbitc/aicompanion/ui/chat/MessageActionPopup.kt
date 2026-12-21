package com.rabbitc.aicompanion.ui.chat

import android.app.Activity
import android.content.res.ColorStateList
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
 * 消息长按菜单：贴着气泡上下的浮层，不是居中的 Dialog。
 *
 * 形态参考 QQ：一行图标 + 文字的圆角卡片，靠气泡的一侧伸出一个 16dp 小三角，
 * 三角尖端对着气泡中心。菜单和气泡之间只留 6dp，**绝不能压住被长按的那条消息**。
 *
 * 位置规则也照 QQ：菜单只落在消息列表范围内（不盖输入框），上下都放得下时弹在
 * 空间更大的一侧——气泡靠下就往上弹；只有一边放得下就用那一边。
 *
 * 三个容易踩的坑：
 * - `showAsDropDown` 的 y 偏移是相对 anchor **底边**算的，不是相对顶边。弹在上方时
 *   必须连 anchor 自己的高度一起减掉；只减菜单高度的话，菜单会整个压在被长按的气泡上。
 * - 三角在「下方弹出」时指上、在「上方弹出」时指下，所以它既要换位置也要转 180°；
 *   三角位置按菜单自己的 left 算，不能用屏幕坐标。
 * - 列表一滚气泡就跑掉了，菜单必须跟着 dismiss；靠 OnScrollListener 收起，dismiss 时反注册。
 */
object MessageActionPopup {

    /**
     * Item 类。
     */
    data class Item(val label: String, val icon: Int, val action: () -> Unit)

    private const val ARROW_WIDTH_DP = 14
    private const val ARROW_HEIGHT_DP = 7
    private const val EDGE_DP = 8
    private const val GAP_DP = 6

    /** [anchor] 是被长按的那个 View（文字气泡 / 图片 / system 行），菜单会贴着它弹。 */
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

        val columns = minOf(4, items.size)
        val cellWidth = dp(64)
        val cardPaddingH = dp(6)
        // 列宽固定：最后一行不足四个时靠左对齐，不会再被等分拉宽
        val width = cellWidth * columns + cardPaddingH * 2
        val arrowWidth = dp(ARROW_WIDTH_DP)
        val arrowHeight = dp(ARROW_HEIGHT_DP)
        val edge = dp(EDGE_DP)
        val gap = dp(GAP_DP)
        lateinit var popup: PopupWindow

        // 和会话长按菜单同一套中性黑白：深灰卡片 + 白字白图标，不随主题色切换。
        val tint = Color.WHITE
        val textColor = Color.WHITE

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(activity, R.drawable.bg_popup_dark)
            setPadding(cardPaddingH, dp(10), cardPaddingH, dp(10))
        }
        items.chunked(columns).forEach { rowItems ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
            }
            rowItems.forEach { item ->
                val cell = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        cellWidth,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    background = ContextCompat.getDrawable(activity, R.drawable.bg_icon_ripple)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        popup.dismiss()
                        item.action()
                    }
                }
                cell.addView(ImageView(activity).apply {
                    setImageResource(item.icon)
                    imageTintList = ColorStateList.valueOf(tint)
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                    contentDescription = null
                })
                cell.addView(TextView(activity).apply {
                    text = item.label
                    textSize = 12f
                    setTextColor(textColor)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(4) }
                })
                row.addView(cell)
            }
            card.addView(row)
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(card)
        }
        // 先量不含三角的卡片高度，用来判断往哪个方向弹、以及算 y 偏移
        root.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val popupHeight = root.measuredHeight + arrowHeight

        val anchorLoc = IntArray(2)
        anchor.getLocationInWindow(anchorLoc)
        val decor = activity.window.decorView
        // 可用范围只算消息列表：菜单盖到输入框上时，三角和输入框会挤在一起，很难看。
        val listLoc = IntArray(2)
        list.getLocationInWindow(listLoc)
        val anchorTop = anchorLoc[1]
        val anchorBottom = anchorLoc[1] + anchor.height
        val roomAbove = anchorTop - listLoc[1]
        val roomBelow = listLoc[1] + list.height - anchorBottom
        val need = popupHeight + gap
        // 气泡靠下就往上弹（QQ 的规律）：两边都放得下时选空间更大的一侧
        val showBelow = when {
            roomAbove < need && roomBelow < need -> roomBelow >= roomAbove
            roomAbove < need -> true
            roomBelow < need -> false
            else -> roomBelow >= roomAbove
        }

        val anchorCenter = anchorLoc[0] + anchor.width / 2f
        val maxLeft = (decor.width - width - edge).coerceAtLeast(edge)
        val left = (anchorCenter - width / 2f).toInt().coerceIn(edge, maxLeft)
        val xOff = left - anchorLoc[0]
        // 三角中心对准气泡中心，再把三角夹在圆角内，免得顶到卡片边角外
        val arrowMargin = (anchorCenter - left - arrowWidth / 2f).toInt()
            .coerceIn(edge, width - arrowWidth - edge)

        val arrow = ImageView(activity).apply {
            setImageResource(R.drawable.ic_popup_arrow_dark)
            layoutParams = LinearLayout.LayoutParams(arrowWidth, arrowHeight).apply {
                marginStart = arrowMargin
            }
            contentDescription = null
        }
        if (showBelow) {
            root.addView(arrow, 0) // 尖朝上，对着气泡底边
        } else {
            arrow.rotation = 180f // 尖朝下，对着气泡顶边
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

        // yOff 相对 anchor 底边：下方 +gap；上方先退掉气泡高度和菜单高度，再在气泡顶边留 gap
        val yOff = if (showBelow) gap else -(anchor.height + popupHeight + gap)
        popup.showAsDropDown(anchor, xOff, yOff)
    }
}
