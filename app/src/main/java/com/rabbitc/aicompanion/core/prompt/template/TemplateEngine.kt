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

    private fun nodesOf(name: String): List<Node> =
        parsed.getOrPut(name) { Parser(tokenize(loader(name))).parseAll() }

    // ---------- 词法 ----------

    private sealed interface Token {
        data class Text(val text: String) : Token
        data class Var(val path: String) : Token
        data class Tag(val name: String, val arg: String) : Token
    }

    private fun tokenize(source: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val text = StringBuilder()
        var i = 0
        while (i < source.length) {
            val varAt = source.indexOf("{{", i)
            val tagAt = source.indexOf("{%", i)
            val commentAt = source.indexOf("{#", i)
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

        fun parseAll(): List<Node> = parseUntil(emptySet()).first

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

        private fun parseIf(cond: String): Node.If {
            val (thenNodes, stop) = parseUntil(setOf("else", "endif"))
            val otherwise = mutableListOf<Node>()
            var terminator = stop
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

        private fun parseFor(arg: String): Node.For {
            val match = Regex("""^(\w+)\s+in\s+(.+)$""").find(arg)
                ?: error("for 语法应为：for item in list（当前：$arg）")
            val (body, stop) = parseUntil(setOf("endfor"))
            require(stop == "endfor") { "for 没有对应的 endfor" }
            pos++
            return Node.For(match.groupValues[1], match.groupValues[2].trim(), body)
        }
    }

    private fun unquote(value: String): String =
        value.removeSurrounding("\"").removeSurrounding("'")

    // ---------- 渲染 ----------

    private class Scope(val parent: Scope?, val vars: Map<String, Any?>) {
        fun lookup(name: String): Any? =
            if (vars.containsKey(name)) vars[name] else parent?.lookup(name)
    }

    private fun renderNodes(nodes: List<Node>, scope: Scope, out: StringBuilder, depth: Int) {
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
                        val vars = HashMap<String, Any?>()
                        vars[node.item] = item
                        vars["loop_index"] = index
                        vars["loop_first"] = index == 0
                        vars["loop_last"] = index == list.lastIndex
                        vars["loop_count"] = list.size
                        renderNodes(node.body, Scope(scope, vars), out, depth)
                    }
                }
                is Node.Include -> renderNodes(nodesOf(node.name), scope, out, depth + 1)
            }
        }
    }

    private fun valueOf(scope: Scope, path: String): Any? {
        val parts = path.split('.')
        var current = scope.lookup(parts.first())
        for (part in parts.drop(1)) {
            current = (current as? Map<*, *>)?.get(part)
            if (current == null) return null
        }
        return current
    }

    private fun isTruthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is String -> value.isNotBlank()
        is Number -> value.toDouble() != 0.0
        is Collection<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        else -> true
    }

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
