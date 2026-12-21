package com.rabbitc.aicompanion.core.tool

/**
 * 把富组件画成自包含 SVG，走现有聊天气泡的 WebView 渲染链。
 *
 * 为什么用 SVG 而不是新增原生气泡：SVG 已经是项目里成熟的渲染目标，
 * 支持主题色注入（调用方把颜色穿进来），改动面最小；而且 SVG 里不含脚本，
 * 和模型画的图走同一套安全边界（不注入 @JavascriptInterface）。
 *
 * 这里只做「静态展示」——进度条按比例、倒计时显示插件给的兜底文案、表单显示字段摘要。
 * 真正可交互的表单在插件画布页用原生 View 渲染（见 PluginCanvasActivity）。
 */
object RichComponentSvg {

    /** 主题色由调用方按当前换肤传入，避免写死色值（AGENTS.md §2.1）。 */
    data class Palette(
        val accent: String,
        val soft: String,
        val text: String,
        val subText: String,
    )

    /**
     * 渲染。
     * @param component 输入参数 component
     * @param palette 输入参数 palette
     */
    fun render(component: RichComponent, palette: Palette): String = when (component) {
        is RichComponent.Progress -> progress(component, palette)
        is RichComponent.Countdown -> countdown(component, palette)
        is RichComponent.Form -> form(component, palette)
    }

    /** 把一组组件拼成多个 SVG 块，方便直接塞进 direct_reply 的 image 数组。 */
    fun renderAll(components: List<RichComponent>, palette: Palette): List<String> =
        components.map { render(it, palette) }

    /**
     * 转义。
     * @param s 字符串
     */
    private fun escape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    /**
     * 进度。
     * @param c 输入参数 c
     * @param p 输入参数 p
     */
    private fun progress(c: RichComponent.Progress, p: Palette): String {
        val pct = (c.value * 100f / c.max).coerceIn(0f, 100f)
        val label = escape(c.label)
        val caption = escape(c.text.ifBlank { "${c.value}/${c.max}" })
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 76" width="320" height="76">
<rect x="1" y="1" width="318" height="74" rx="12" fill="${p.soft}"/>
<text x="14" y="26" font-size="14" fill="${p.text}" font-family="sans-serif">$label</text>
<text x="306" y="26" font-size="13" text-anchor="end" fill="${p.subText}" font-family="sans-serif">$caption</text>
<rect x="14" y="42" width="292" height="12" rx="6" fill="${p.soft}"/>
<rect x="14" y="42" width="${(292 * pct / 100f).toInt().coerceAtLeast(2)}" height="12" rx="6" fill="${p.accent}"/>
</svg>""".trimIndent()
    }

    /**
     * 倒计时。
     * @param c 输入参数 c
     * @param p 输入参数 p
     */
    private fun countdown(c: RichComponent.Countdown, p: Palette): String {
        val label = escape(c.label)
        val caption = escape(c.text.ifBlank { c.deadline })
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 84" width="320" height="84">
<rect x="1" y="1" width="318" height="82" rx="12" fill="${p.soft}"/>
<circle cx="40" cy="42" r="20" fill="none" stroke="${p.accent}" stroke-width="3"/>
<line x1="40" y1="42" x2="40" y2="30" stroke="${p.accent}" stroke-width="3" stroke-linecap="round"/>
<line x1="40" y1="42" x2="50" y2="46" stroke="${p.accent}" stroke-width="3" stroke-linecap="round"/>
<text x="70" y="36" font-size="14" fill="${p.text}" font-family="sans-serif">$label</text>
<text x="70" y="58" font-size="15" font-weight="bold" fill="${p.accent}" font-family="sans-serif">$caption</text>
</svg>""".trimIndent()
    }

    /**
     * 生成表单。
     * @param c 输入参数 c
     * @param p 输入参数 p
     */
    private fun form(c: RichComponent.Form, p: Palette): String {
        val title = escape(c.title.ifBlank { c.id })
        val lines = c.fields.take(4).joinToString("\n") { f ->
            val name = escape(f.label.ifBlank { f.key })
            val preview = if (f.type == "choice") f.options.take(3).joinToString(" / ", transform = ::escape)
                          else escape(f.default.ifBlank { "（待填写）" })
            """<text x="18" y="${80 + c.fields.indexOf(f) * 24}" font-size="13" fill="${p.text}" font-family="sans-serif">$name：$preview</text>"""
        }
        val height = 56 + c.fields.take(4).size * 24 + 34
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 $height" width="320" height="$height">
<rect x="1" y="1" width="318" height="${height - 2}" rx="12" fill="${p.soft}"/>
<text x="18" y="32" font-size="15" font-weight="bold" fill="${p.accent}" font-family="sans-serif">$title</text>
$lines
<rect x="18" y="${height - 34}" width="284" height="24" rx="12" fill="${p.accent}"/>
<text x="160" y="${height - 18}" font-size="13" fill="#FFFFFF" text-anchor="middle" font-family="sans-serif">${escape(c.submit)}</text>
</svg>""".trimIndent()
    }
}
