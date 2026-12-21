package com.rabbitc.aicompanion.core.plugin

import android.text.Spanned
import androidx.core.text.HtmlCompat

/**
 * 插件 README 的轻量 Markdown 渲染。
 *
 * 只支持插件介绍常用的标题、列表、粗体、行内代码与代码块；不加载图片、不执行 HTML，
 * 避免把插件包内容变成任意 UI 注入面。
 */
object PluginMarkdown {
    /**
     * 渲染。
     * @param raw 原始输入
     */
    fun render(raw: String): Spanned {
        val html = buildString {
            var inCode = false
            raw.lineSequence().forEach { line ->
                when {
                    line.trim().startsWith("```") -> {
                        inCode = !inCode
                        append("<br>")
                    }
                    inCode -> append("<tt>").append(escape(line)).append("</tt><br>")
                    line.startsWith("### ") -> append("<p><b>").append(inline(line.removePrefix("### "))).append("</b></p>")
                    line.startsWith("## ") -> append("<p><b><big>").append(inline(line.removePrefix("## "))).append("</big></b></p>")
                    line.startsWith("# ") -> append("<p><b><big>").append(inline(line.removePrefix("# "))).append("</big></b></p>")
                    line.startsWith("- ") || line.startsWith("* ") ->
                        append("• ").append(inline(line.substring(2))).append("<br>")
                    line.isBlank() -> append("<br>")
                    else -> append(inline(line)).append("<br>")
                }
            }
        }
        return HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY)
    }

    /**
     * 内联展开。
     * @param text 文本
     */
    private fun inline(text: String): String {
        var out = escape(text)
        out = out.replace(Regex("\\*\\*(.+?)\\*\\*"), "<b>$1</b>")
        out = out.replace(Regex("`(.+?)`"), "<tt>$1</tt>")
        return out
    }

    /**
     * 转义。
     * @param text 文本
     */
    private fun escape(text: String): String = buildString {
        text.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                else -> append(ch)
            }
        }
    }
}
