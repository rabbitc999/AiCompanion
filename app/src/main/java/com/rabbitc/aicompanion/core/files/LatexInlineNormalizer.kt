package com.rabbitc.aicompanion.core.files

/**
 * 把各种 LaTeX 公式定界符归一化成 Markwon 认识的 `$$...$$`。
 *
 * 为什么需要这一层：Markwon 的 `JLatexMathPlugin` 行内定界符是「同一行内的一对 `$$`」，
 * 块级定界符是「独占一行的 `$$`」。而常见文档用的是另外三套写法——行内 `$...$` 与
 * `\(...\)`，块级 `$$...$$`（独占行）与 `\[...\]`。直接喂给 Markwon，只有 `$$` 那套
 * 能出来，其余原样显示成 `$ m $`、`\( m \)`，看起来就是「行内公式没支持」。
 *
 * 转换规则（逐行处理，纯文本、不解析语义）：
 * - 三个反引号围起来的代码块内的内容原样保留，避免把 `$HOME`、`\[` 之类改坏；
 * - 块级标记 `\[` / `\]` 与独占行 `$$` 用状态机配对，公式正文原样透传，结束统一成 `$$`；
 * - 正文里的 `$...$`、`\(...\)` 补成 `$$...$$`；同一行的 `\[...\]` 转成独占行块级。
 *
 * 这一层只服务于「预览显示」，不改原文件内容——另存出去的仍是原始字节。
 */
object LatexInlineNormalizer {

    /** 行内 `$...$`：前后不能紧邻另一个 `$`（排除 `$$`），内容非空且不含换行。 */
    private val INLINE_DOLLAR = Regex("""(?<!\$)\$([^$\n]+)\$(?!\$)""")

    /**
     * 行内 `\(...\)`：LaTeX 标准写法。内容用非贪婪，遇到最近的 `\)` 就停，
     * 这样 `\(f(x) = x^2\)` 里的普通 `)` 不会被误当成结束。
     */
    private val INLINE_PAREN = Regex("""\\\(([^\n]+?)\\\)""")

    /** 同一行的 `\[...\]` 块级；跨行的由 [normalize] 里的状态机处理。 */
    private val BLOCK_BRACKET_SINGLE = Regex("""\\\[([^\n]+?)\\\]""")

    /**
     * 这段文本里是否出现任意一种可归一化的公式定界符。
     * 给 md 判定用：只有公式、没有标题/表格/粗体的文档也要按 Markdown 渲染。
     */
    fun hasFormula(raw: String): Boolean =
        INLINE_DOLLAR.containsMatchIn(raw) ||
            INLINE_PAREN.containsMatchIn(raw) ||
            BLOCK_BRACKET_SINGLE.containsMatchIn(raw) ||
            raw.lineSequence().any {
                val t = it.trimStart()
                t == "\$\$" || t.startsWith("\\[")
            }

    /**
     * 执行归一化。返回新字符串，输入不变。
     *
     * @param markdown 原始 Markdown 全文（不截断）
     * @return 公式定界符已改成 Markwon 可识别形式的全文
     */
    fun normalize(markdown: String): String {
        val out = StringBuilder()
        var inFence = false
        /** 块级公式的结束标记：进入块后非 null，取值为 `$$` 或 `\]`。 */
        var blockClose: String? = null
        // 用 lineSequence 逐行处理，自己拼 \n：appendLine() 会在末行后再补一个换行，
        // 让输出比输入多一个空行，Markwon 眼里就多出一个段落。
        var first = true
        markdown.lineSequence().forEach { line ->
            if (!first) out.append('\n')
            first = false
            val trimmed = line.trimStart()
            when {
                // ``` 围栏开关行本身也原样输出
                trimmed.startsWith("```") -> {
                    inFence = !inFence
                    out.append(line)
                }
                // 代码块内一切照旧
                inFence -> out.append(line)
                // 块级公式正文：原样透传，只认结束标记。$$ 块保留原行（含缩进），
                // \] 块结束要换成 $$ 才能被 Markwon 认出来。
                blockClose != null -> {
                    if (trimmed == blockClose) {
                        out.append(if (blockClose == "\$\$") line else "\$\$")
                        blockClose = null
                    } else {
                        out.append(line)
                    }
                }
                // \[ 开始块级：同一行就闭合的（\[...\]）直接转成独占行；否则进状态机
                trimmed.startsWith("\\[") -> {
                    val rest = trimmed.removePrefix("\\[").trim()
                    if (rest.endsWith("\\]")) {
                        out.append("\$\$\n")
                            .append(rest.removeSuffix("\\]").trim())
                            .append("\n\$\$")
                    } else {
                        out.append("\$\$")
                        if (rest.isNotEmpty()) out.append('\n').append(rest)
                        blockClose = "\\]"
                    }
                }
                // $$ 开始块级（原有逻辑，结束也是 $$）；保留原行缩进
                trimmed == "\$\$" -> {
                    out.append(line)
                    blockClose = "\$\$"
                }
                // 孤立的 \] 或已经是 $$...$$ 的行内：原样
                trimmed == "\\]" || trimmed.startsWith("\$\$") -> out.append(line)
                // 普通正文：行内两种补成 $$...$$，单行块级 \[...\] 转成独占行
                else -> {
                    var result = BLOCK_BRACKET_SINGLE.replace(line) { match ->
                        "\$\$\n" + match.groupValues[1].trim() + "\n\$\$"
                    }
                    result = INLINE_DOLLAR.replace(result) { "\$\$" + it.groupValues[1] + "\$\$" }
                    result = INLINE_PAREN.replace(result) { "\$\$" + it.groupValues[1] + "\$\$" }
                    out.append(result)
                }
            }
        }
        return out.toString()
    }
}
