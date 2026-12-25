package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DSH 的「稳定 system + 动态上下文」拆分：稳定区不能随扮演资料 / 记忆变化。 */
class DshPromptAssemblyTest {

    private fun companion(longDoc: String = "她是我的老朋友") = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            """{"longDoc":"$longDoc"}""",
            RelationProfile(RelationKind.BESTIE, "FEMALE", "MALE"),
        ),
    )

    @Test
    fun `stable prompt excludes roleplay`() {
        val p = PromptAssembler.buildStableSystemPrompt(companion())
        assertTrue(p.contains("你是「小雪」"))
        assertFalse("扮演长文本不能进稳定区", p.contains("她是我的老朋友"))
        assertFalse("好感度不能进稳定区", p.contains("好感度："))
        assertTrue(p.contains("边界："))
    }

    @Test
    fun `volatile context keeps roleplay and relation directive`() {
        val p = PromptAssembler.buildVolatileContext(companion())
        assertTrue("扮演长文本应在动态区最前", p.trimStart().startsWith("角色设定资料"))
        assertTrue(p.contains("她是我的老朋友"))
        assertTrue("动态区应有 relation 字段说明", p.contains("relation 字段"))
        assertFalse("动态区不应重复身份段", p.contains("你是「小雪」"))
    }

    @Test
    fun `roleplay changes only the volatile block`() {
        val stableA = PromptAssembler.buildStableSystemPrompt(companion("资料甲"))
        val stableB = PromptAssembler.buildStableSystemPrompt(companion("资料乙"))
        val volatileA = PromptAssembler.buildVolatileContext(companion("资料甲"))
        val volatileB = PromptAssembler.buildVolatileContext(companion("资料乙"))

        assertTrue("稳定区必须逐字一致", stableA == stableB)
        assertTrue("动态区应随扮演资料变化", volatileA != volatileB)
    }

    @Test
    fun `dsh plan starts with stable system and ends with context when no current`() {
        val plan = DshContext.assemble(
            companion = companion(),
            relationLocked = false,
            history = emptyList(),
            current = null,
        )
        assertTrue(plan.system == PromptAssembler.buildStableSystemPrompt(companion()))
        assertTrue(plan.messages.first().content == plan.system)
        assertTrue(plan.messages.last().content.startsWith(DshContext.CONTEXT_HEADER.trim()))
    }
}
