package com.rabbitc.aicompanion.ui.plugincanvas

import android.content.Context
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.tool.RichComponent

/**
 * 把 [RichComponent.Form] 画成原生输入控件，提交走宿主的 [onSubmit] 回调。
 *
 * 为什么原生而非 WebView 表单：表单要收集用户的真实输入并回传插件，
 * 而聊天 / 画布里的 WebView 明确不注入 @JavascriptInterface（不可信输入的安全边界）。
 * 只用 EditText / Spinner 这类系统控件，颜色走主题语义属性，跟随换肤。
 */
object CanvasFormRenderer {

    /** 把单个表单铺进 [container]；返回提交回调需要的字段读取器。 */
    fun render(
        context: Context,
        form: RichComponent.Form,
        container: LinearLayout,
        onSubmit: (RichComponent.Form, Map<String, String>) -> Unit,
    ) {
        val accent = ThemeStyle.color(context, R.attr.mcAccentDeep)

        container.addView(TextView(context).apply {
            text = form.title.ifBlank { form.id }
            textSize = 16f
            setTextColor(accent)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(context, 8) }
        })

        // 每个字段记一个读取器：choice 取 Spinner 选中项，text 取 EditText 内容。
        val readers = mutableMapOf<String, () -> String>()
        form.fields.forEach { field ->
            container.addView(TextView(context).apply {
                text = field.label.ifBlank { field.key }
                textSize = 13f
                setTextColor(ThemeStyle.color(context, R.attr.mcAccentDeep))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(context, 10) }
            })
            when (field.type) {
                "choice" -> {
                    val values = field.options.toList()
                    val spinner = Spinner(context, android.R.attr.spinnerStyle).apply {
                        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, values).apply {
                            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                        }
                        val initial = values.indexOf(field.default).let { if (it < 0) 0 else it }
                        setSelection(initial)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                        )
                    }
                    readers[field.key] = { spinner.selectedItem?.toString().orEmpty() }
                    container.addView(spinner)
                }
                else -> {
                    val input = EditText(context).apply {
                        setText(field.default)
                        textSize = 14f
                        maxLines = 3
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                        )
                    }
                    readers[field.key] = { input.text.toString() }
                    container.addView(input)
                }
            }
        }

        container.addView(TextView(context).apply {
            text = form.submit
            textSize = 15f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setTextColor(accent)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 50),
            ).apply { topMargin = dp(context, 12) }
            setOnClickListener { onSubmit(form, readers.mapValues { (_, read) -> read() }) }
        })
    }

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param context 上下文
     * @param value 值
     * @return Int 类型结果
     */
    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
