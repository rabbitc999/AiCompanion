package com.rabbitc.aicompanion.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行内公式归一化的单元测试。
 *
 * 这里验证的是「喂给 Markwon 之前的文本长什么样」——纯字符串变换，不需要 Android 环境。
 */
class LatexInlineNormalizerTest {

    @Test
    fun `行内单美元补成双美元`() {
        assertEquals("质量 $$ m $$ (kg)", LatexInlineNormalizer.normalize("质量 $ m $ (kg)"))
    }

    @Test
    fun `同一行多个行内公式都转换`() {
        val src = "当 $ v < v_{\\max} $ 且 $ F_{\\text{net}} = 0 $ 时"
        val expected = "当 $$ v < v_{\\max} $$ 且 $$ F_{\\text{net}} = 0 $$ 时"
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `块级公式整段原样保留`() {
        val src = "$$\nm \\frac{\\mathrm{d}v}{\\mathrm{d}t} = F_{\\text{trac}}\n$$"
        assertEquals(src, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `块级公式之间夹着的行内公式不误转`() {
        // 块级状态打开后，正文行原样透传；关闭后行内公式恢复正常转换
        val src = "$$\nE = mc^2\n$$\n其中 $ E $ 为能量"
        val expected = "$$\nE = mc^2\n$$\n其中 $$ E $$ 为能量"
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `反引号代码块内的美元不转换`() {
        val src = "```bash\necho \$HOME\n```\n公式 $ x $"
        val expected = "```bash\necho \$HOME\n```\n公式 $$ x $$"
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `已经是双美元的行内公式不被重复加美元`() {
        val src = "行内 \$\$x\$\$ 和块级\n\$\$\ny\n\$\$"
        assertEquals(src, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `未成对的单美元保持原样`() {
        assertEquals("价格是 5 美元 $ 左右", LatexInlineNormalizer.normalize("价格是 5 美元 $ 左右"))
    }

    @Test
    fun `真实文档片段——表格与列表里的行内公式都能转换`() {
        val src = listOf(
            "| 阶段 | 净力 |",
            "| :--- | :--- |",
            "| 巡航 | $ F_{\\text{net}} = 0 $ |",
            "",
            "   $$",
            "   T_{\\text{access}} = 2 t_{\\text{access}}",
            "   $$",
            "",
            "其中 $ S / v_{\\max} $ 为理论时间。",
        ).joinToString("\n")
        val expected = listOf(
            "| 阶段 | 净力 |",
            "| :--- | :--- |",
            "| 巡航 | $$ F_{\\text{net}} = 0 $$ |",
            "",
            "   $$",
            "   T_{\\text{access}} = 2 t_{\\text{access}}",
            "   $$",
            "",
            "其中 $$ S / v_{\\max} $$ 为理论时间。",
        ).joinToString("\n")
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    // ------------------------------------------------------- LaTeX \(...\) / \[...\]

    @Test
    fun `括号行内公式转成双美元`() {
        assertEquals(
            "质量 $$ m $$ (kg)",
            LatexInlineNormalizer.normalize("质量 \\( m \\) (kg)"),
        )
    }

    @Test
    fun `括号公式里的普通右括号不被误当作结束`() {
        // \(f(x) = x^2\) 中间的 ) 是公式正文，非贪婪匹配要找到最后的 \) 才停
        assertEquals(
            "函数 \$\$f(x) = x^2\$\$ 是抛物线",
            LatexInlineNormalizer.normalize("函数 \\(f(x) = x^2\\) 是抛物线"),
        )
    }

    @Test
    fun `同一行多个括号公式都转换`() {
        val src = "当 \\( v < v_{\\max} \\) 且 \\( F_{\\text{net}} = 0 \\) 时"
        val expected = "当 $$ v < v_{\\max} $$ 且 $$ F_{\\text{net}} = 0 $$ 时"
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `跨行方括号块级公式转成独占行双美元`() {
        val src = "\\[\nE = mc^2\n\\]\n正文"
        val expected = "$$\nE = mc^2\n$$\n正文"
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `同一行方括号块级公式转成独占行双美元`() {
        assertEquals(
            "\$\$\nE = mc^2\n\$\$",
            LatexInlineNormalizer.normalize("\\[E = mc^2\\]"),
        )
    }

    @Test
    fun `方括号块内正文原样透传不转换行内公式`() {
        val src = "\\[\nE = $ x $\n\\]"
        val expected = "$$\nE = $ x $\n$$"
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `代码围栏内的括号公式不转换`() {
        val src = "```latex\n\\( x^2 \\)\n```\n正文 \\( y \\)"
        val expected = "```latex\n\\( x^2 \\)\n```\n正文 $$ y $$"
        assertEquals(expected, LatexInlineNormalizer.normalize(src))
    }

    @Test
    fun `hasFormula 认识四种定界符`() {
        assertTrue(LatexInlineNormalizer.hasFormula("行内 \$x\$"))
        assertTrue(LatexInlineNormalizer.hasFormula("行内 \\(x\\)"))
        assertTrue(LatexInlineNormalizer.hasFormula("\\[\nx\n\\]"))
        assertTrue(LatexInlineNormalizer.hasFormula("块级\n\$\$\nx\n\$\$"))
        assertFalse(LatexInlineNormalizer.hasFormula("纯文字，没有公式"))
    }
}
