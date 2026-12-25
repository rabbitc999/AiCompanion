package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * system prompt 的**缓存前缀**布局。
 *
 * DeepSeek 按输入前缀匹配算缓存命中，命中价只有未命中的 1/50。
 * 口径是：**不变的放前面，会变的放最后。**
 *
 * 删除好感度 / 补充设定后，稳定区保留身份、关系称谓、表达规范、画图、边界；
 * 动态区以文字扮演资料（`longDoc`）开头，后接 relation 字段说明、情绪、摘要等。
 * 这几条断言防止有人把频繁变化的资料挪回稳定区。
 */
class PromptPrefixStabilityTest {

    private fun companion(longDoc: String = "她是我的老朋友") = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            """{"longDoc":"$longDoc"}""",
            RelationProfile(RelationKind.BESTIE, "FEMALE", "MALE"),
        ),
    )

    private fun prompt(longDoc: String = "她是我的老朋友"): String =
        PromptAssembler.buildSystemPrompt(companion(longDoc))

    // ---------------------------------------------------------------- 前缀稳定

    @Test
    fun `changing roleplay doc keeps the stable prefix identical`() {
        // 文字扮演资料可随时编辑：改了之后稳定区一个字节都不能变
        val a = PromptAssembler.buildStableSystemPrompt(companion("资料甲"))
        val b = PromptAssembler.buildStableSystemPrompt(companion("资料乙"))
        assertEquals("扮演资料不能打穿 system 前缀", a, b)

        // 合并后的最终 prompt 应从「角色设定资料」处分叉
        val low = prompt("资料甲")
        val high = prompt("资料乙")
        val commonLen = low.zip(high).takeWhile { (x, y) -> x == y }.size
        val diverged = low.substring(commonLen)
        assertTrue(
            "分叉点应落在动态区的扮演资料处，实际接的是「${diverged.take(30)}」",
            diverged.startsWith("资料甲") || diverged.startsWith("甲"),
        )
        val prefix = low.substring(0, commonLen)
        assertFalse("稳定前缀不能包含扮演资料甲", prefix.contains("资料甲"))
        assertFalse("稳定前缀不能包含扮演资料乙", prefix.contains("资料乙"))
    }

    @Test
    fun `roleplay doc appears only in the volatile zone`() {
        val p = prompt("怕冷，冬天喜欢热牛奶")
        val roleplayIdx = p.indexOf("怕冷，冬天喜欢热牛奶")
        val boundaryIdx = p.indexOf("边界：")
        val feelingIdx = p.indexOf("【你此刻的状态与分寸】")

        assertTrue("扮演资料没注入", roleplayIdx > 0)
        assertTrue("扮演资料必须在边界之后", roleplayIdx > boundaryIdx)
        assertTrue("扮演资料必须在动态区标题之前", roleplayIdx < feelingIdx)
        assertFalse("稳定区不能包含扮演资料", p.substring(0, boundaryIdx).contains("怕冷"))
    }

    @Test
    fun `stable sections come before volatile ones`() {
        val p = prompt()
        val identity = p.indexOf("你是「小雪」")
        val relationKind = p.indexOf("你们的关系：闺蜜")
        val styleRule = p.indexOf("表达规范")
        val drawRule = p.indexOf("你可以直接画图")
        val boundary = p.indexOf("边界：")
        val roleplay = p.indexOf("角色设定资料")
        val feeling = p.indexOf("【你此刻的状态与分寸】")

        for ((name, idx) in listOf(
            "身份" to identity, "关系称谓" to relationKind, "表达规范" to styleRule,
            "画图能力" to drawRule, "边界" to boundary, "扮演资料" to roleplay, "动态区标题" to feeling,
        )) {
            assertTrue("$name 段没找到", idx >= 0)
        }

        assertTrue("身份应在关系称谓前", identity < relationKind)
        assertTrue("关系称谓应在表达规范前", relationKind < styleRule)
        assertTrue("表达规范应在画图能力前", styleRule < drawRule)
        assertTrue("画图能力应在边界前", drawRule < boundary)
        assertTrue("扮演资料必须在边界之后", roleplay > boundary)
        assertTrue("动态区标题必须在边界之后", feeling > boundary)
    }

    // ---------------------------------------------------------------- 内容没丢

    @Test
    fun `relation kind and roleplay doc are both present`() {
        val p = prompt("怕冷，冬天喜欢热牛奶")
        assertTrue("缺关系称谓", p.contains("闺蜜"))
        assertTrue("缺扮演资料", p.contains("怕冷，冬天喜欢热牛奶"))
    }

    @Test
    fun `roleplay doc starts the volatile zone`() {
        val stable = PromptAssembler.buildStableSystemPrompt(companion())
        assertFalse("扮演资料不应再进稳定区", stable.contains("她是我的老朋友"))

        val volatile = PromptAssembler.buildVolatileContext(companion = companion())
        assertTrue(
            "扮演资料应是动态区第一块，实际开头：${volatile.take(40)}",
            volatile.trimStart().startsWith("角色设定资料"),
        )
    }

    @Test
    fun `directive instruction is kept`() {
        // 这条最容易被重构弄丢：丢了模型就永远不填 relation
        val p = prompt()
        assertTrue("缺少 relation 字段说明", p.contains("relation 字段"))
        assertFalse("relation 协议不应再出现 delta", p.contains("\"delta\""))
    }

    @Test
    fun `locked relation still suppresses directive`() {
        val locked = PromptAssembler.buildSystemPrompt(
            companion(), relationLocked = true,
        )
        assertFalse("锁定时不该教模型改关系", locked.contains("relation 字段"))
        assertTrue("锁定时应说明已锁", locked.contains("锁定"))
    }

    @Test
    fun `unrelated fields do not break the prefix`() {
        assertEquals(prompt(), prompt())
    }
}
