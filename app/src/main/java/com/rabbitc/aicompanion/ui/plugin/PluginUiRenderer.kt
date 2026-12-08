package com.rabbitc.aicompanion.ui.plugin

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.setPadding
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.plugin.PluginUiNode

/**
 * 把 [PluginUiNode] 渲染成原生 View。
 *
 * 只创建四类基础控件，不 inflation 插件提供的布局、不注入 WebView JS——
 * 这是 §3.4 的硬边界。所有颜色 / 尺寸走项目资源与语义属性，跟随换肤。
 */
object PluginUiRenderer {

    fun render(context: Context, node: PluginUiNode, onClick: (String, String) -> Unit): View =
        when (node.type) {
            "card" -> LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(context, 12))
                node.children.forEach { addView(render(context, it, onClick)) }
            }
            "row" -> LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                node.children.forEach { addView(render(context, it, onClick)) }
            }
            "label" -> TextView(context).apply {
                text = node.text
                setTextColor(resolveColor(context, R.attr.mcAccentDeep))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            "button" -> Button(context).apply {
                text = node.text.ifBlank { node.id }
                setOnClickListener { onClick(node.id, node.payload) }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            else -> View(context)
        }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun resolveColor(context: Context, attr: Int): Int {
        val a = context.obtainStyledAttributes(intArrayOf(attr))
        val color = a.getColor(0, android.graphics.Color.BLACK)
        a.recycle()
        return color
    }
}
