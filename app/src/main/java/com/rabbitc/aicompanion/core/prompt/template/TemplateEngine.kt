package com.rabbitc.aicompanion.core.prompt.template

/**
 * 提示词模板引擎：只做提示词够用的一小套，语法参考 HareParse 的 tmpl。
 *
 * ```
 * {{ path.to.value }}                      变量替换；缺失输出空串，不抛错
 * {% if cond %} … {% else %} … {% endif %} 真值判断（非空字符串 / true / 非空数组 / 非 0）
 * {% for item in list %} … {% endfor %}    遍历数组，循环内可用
 *                                          loop_index / loop_first / loop_last / loop_count
 * {% include "名字" %}                     插入另一段模板（片段里可继续 include）
 * {# 注释 #}                               解析时丢掉
 * ```
 *
 * 刻意不做表达式求值：模板都是客户端自己的，条件只有「这个块有没有」。
 * 变量不转义——输出的是给模型的纯文本，不是 HTML。
 */
class TemplateEngine(private val loader: (String) -> String) {

    private val parsed = HashMap<String, List<Node>>()

    /** 渲染一个模板；[model] 里可以放字符串、布尔、数字、列表（元素可以是 Map）。 */
    fun render(name: String, model: Map<String, Any?>): String {
        val out = StringBuilder()
        renderNodes(nodesOf(name), Scope(null, model), out, depth = 0)
        return out.toString()
    }

    /**
     * 切分模板节点并缓存。
     * @param name 模板名
     * @return 解析后的节点列表；同一模板只解析一次，避免每次渲染都重新分词
     */
    private fun nodesOf(name: String): List<Node> =
        parsed.getOrPut(name) { Parser(tokenize(loader(name))).parseAll() }

    // ---------- 词法 ----------

    private sealed interface Token {
        data class Text(val text: String) : Token
        data class Var(val path: String) : Token
        data class Tag(val name: String, val arg: String) : Token
    }

    /**
     * 把模板源码切成文本 / 变量 / 标签 token。
     * @param source 模板源码
     * @return token 序列；`{# ... #}` 注释直接丢弃
     */
    private fun tokenize(source: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val text = StringBuilder()
        var i = 0
        while (i < source.length) {
            val varAt = source.indexOf("{{", i)
            val tagAt = source.indexOf("{%", i)
            val commentAt = source.indexOf("{#", i)
            // 三种标记里取最靠前的那个，先出现的先处理，保证替换顺序与书写顺序一致。
            val next = listOf(varAt, tagAt, commentAt).filter { it >= 0 }.minOrNull()
            if (next == null) {
                text.append(source, i, source.length)
                break
            }
            if (next > i) text.append(source, i, next)
            if (text.isNotEmpty()) {
                tokens += Token.Text(text.toString())
                text.clear()
            }
            when (next) {
                varAt -> {
                    val end = source.indexOf("}}", next + 2)
                    require(end >= 0) { "模板里有没闭合的 {{" }
                    tokens += Token.Var(source.substring(next + 2, end).trim())
                    i = end + 2
                }
                tagAt -> {
                    val end = source.indexOf("%}", next + 2)
                    require(end >= 0) { "模板里有没闭合的 {%" }
                    tokens += tokenTag(source.substring(next + 2, end).trim())
                    i = end + 2
                }
                else -> {
                    val end = source.indexOf("#}", next + 2)
                    require(end >= 0) { "模板里有没闭合的 {#" }
                    i = end + 2
                }
            }
        }
        if (text.isNotEmpty()) tokens += Token.Text(text.toString())
        return tokens
    }

    /**
     * 把标签内容拆成「标签名 + 参数」。
     * @param body 标签体内文本（如 `if moodEnabled`）
     * @return 标签 token；无空格时参数为空串（如 `endif`）
     */
    private fun tokenTag(body: String): Token.Tag {
        val space = body.indexOfFirst { it.isWhitespace() }
        return if (space < 0) {
            Token.Tag(body, "")
        } else {
            Token.Tag(body.substring(0, space), body.substring(space + 1).trim())
        }
    }

    // ---------- 语法 ----------

    private sealed interface Node {
        data class Text(val text: String) : Node
        data class Var(val path: String) : Node
        data class If(val cond: String, val then: List<Node>, val otherwise: List<Node>) : Node
        data class For(val item: String, val listPath: String, val body: List<Node>) : Node
        data class Include(val name: String) : Node
    }

    private inner class Parser(private val tokens: List<Token>) {
        private var pos = 0

        /**
         * 解析全部 token。
         * @return 完整的节点列表
         */
        fun parseAll(): List<Node> = parseUntil(emptySet()).first

        /**
         * 顺序解析 token，直到遇到 [stops] 里的结束标签之一。
         * @param stops 作为停止信号的标签名集合（如 `endif`、`else`）
         * @return 节点列表 + 触发停止的标签名；到文件末尾则停止名为 null
         */
        private fun parseUntil(stops: Set<String>): Pair<List<Node>, String?> {
            val out = mutableListOf<Node>()
            while (pos < tokens.size) {
                when (val token = tokens[pos]) {
                    is Token.Text -> {
                        out += Node.Text(token.text)
                        pos++
                    }
                    is Token.Var -> {
                        out += Node.Var(token.path)
                        pos++
                    }
                    is Token.Tag -> {
                        if (token.name in stops) return out to token.name
                        when (token.name) {
                            "if" -> {
                                pos++
                                out += parseIf(token.arg)
                            }
                            "for" -> {
                                pos++
                                out += parseFor(token.arg)
                            }
                            "include" -> {
                                pos++
                                out += Node.Include(unquote(token.arg))
                            }
                            else -> error("未知模板标签：${token.name}")
                        }
                    }
                }
            }
            return out to null
        }

        /**
         * 解析一个 if 块（含可选 else）。
         * @param cond 条件变量名（真值由 [isTruthy] 判定）
         * @return 条件节点；缺 `endif` 会直接报错，避免模板静默渲染错内容
         */
        private fun parseIf(cond: String): Node.If {
            val (thenNodes, stop) = parseUntil(setOf("else", "endif"))
            val otherwise = mutableListOf<Node>()
            var terminator = stop
            // else 分支存在才继续解析，否则 terminator 已是 endif。
            if (terminator == "else") {
                pos++
                val (elseNodes, stop2) = parseUntil(setOf("endif"))
                otherwise += elseNodes
                terminator = stop2
            }
            require(terminator == "endif") { "if 没有对应的 endif" }
            pos++
            return Node.If(cond, thenNodes, otherwise)
        }

        /**
         * 解析循环。
         * @param arg 输入参数 arg
         */
        private fun parseFor(arg: String): Node.For {
            val match = Regex("""^(\w+)\s+in\s+(.+)$""").find(arg)
                ?: error("for 语法应为：for item in list（当前：$arg）")
            val (body, stop) = parseUntil(setOf("endfor"))
            require(stop == "endfor") { "for 没有对应的 endfor" }
            pos++
            return Node.For(match.groupValues[1], match.groupValues[2].trim(), body)
        }
    }

    /**
     * 去除引号。
     * @param value 值
     */
    private fun unquote(value: String): String =
        value.removeSurrounding("\"").removeSurrounding("'")

    // ---------- 渲染 ----------

    private class Scope(val parent: Scope?, val vars: Map<String, Any?>) {
        /**
         * 沿作用域链由内向外查找变量。
         * @param name 变量名
         * @return 最近一层命中的值；全链都没有返回 null（循环内可覆盖外层同名变量）
         */
        fun lookup(name: String): Any? =
            if (vars.containsKey(name)) vars[name] else parent?.lookup(name)
    }

    /**
     * 递归渲染节点到 [out]。
     * @param nodes 待渲染节点
     * @param scope 当前变量作用域（含父链）
     * @param out 输出缓冲区
     * @param depth 当前 include 层数，用于防止无限递归
     */
    private fun renderNodes(nodes: List<Node>, scope: Scope, out: StringBuilder, depth: Int) {
        // include 可能自引用，限制层数防止栈溢出；8 层足够覆盖真实模板的嵌套。
        require(depth <= MAX_INCLUDE_DEPTH) { "模板 include 层数过深" }
        for (node in nodes) {
            when (node) {
                is Node.Text -> out.append(node.text)
                is Node.Var -> out.append(asText(valueOf(scope, node.path)))
                is Node.If -> if (isTruthy(valueOf(scope, node.cond))) {
                    renderNodes(node.then, scope, out, depth)
                } else {
                    renderNodes(node.otherwise, scope, out, depth)
                }
                is Node.For -> {
                    val list = valueOf(scope, node.listPath) as? List<*> ?: emptyList<Any?>()
                    list.forEachIndexed { index, item ->
                        // 每轮循环套一层子 Scope：loop_* 只对当前轮可见，退出即失效。
                        val vars = HashMap<String, Any?>()
                        vars[node.item] = item
                        vars["loop_index"] = index
                        vars["loop_first"] = index == 0
                        vars["loop_last"] = index == list.lastIndex
                        vars["loop_count"] = list.size
                        renderNodes(node.body, Scope(scope, vars), out, depth)
                    }
                }
                // include 共享当前 scope 但 depth+1，子模板能读到外层变量。
                is Node.Include -> renderNodes(nodesOf(node.name), scope, out, depth + 1)
            }
        }
    }

    /**
     * 按点号路径取值（如 `mood.badge`）。
     * @param scope 当前作用域
     * @param path 点号分隔的变量路径
     * @return 命中的值；任一级缺失返回 null，不抛错（模板缺值当空串处理）
     */
    private fun valueOf(scope: Scope, path: String): Any? {
        val parts = path.split('.')
        var current = scope.lookup(parts.first())
        for (part in parts.drop(1)) {
            current = (current as? Map<*, *>)?.get(part)
            if (current == null) return null
        }
        return current
    }

    /**
     * 按模板口径判定真值：非空串、true、非 0、非空集合都为真。
     * @param value 待判定值
     * @return 是否为真；未知类型一律按真处理
     */
    private fun isTruthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is String -> value.isNotBlank()
        is Number -> value.toDouble() != 0.0
        is Collection<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        else -> true
    }

    /**
     * 把变量值转成给模型的纯文本。
     * @param value 变量值
     * @return 文本表示；null 输出空串，布尔输出 true/false
     */
    private fun asText(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Boolean -> if (value) "true" else "false"
        else -> value.toString()
    }

    private companion object {
        const val MAX_INCLUDE_DEPTH = 8
    }
}
