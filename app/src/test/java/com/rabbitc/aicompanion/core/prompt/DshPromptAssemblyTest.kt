package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DSH 的「稳定 system + 动态上下文」拆分：稳定区不能随好感度/记忆变化。 */
class DshPromptAssemblyTest {

    private fun companion(affinity: Int = 50) = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            "{}",
            RelationProfile(RelationKind.BESTIE, affinity, "她是我的老朋友", "FEMALE", "MALE"),
        ),
    )

    private val memories = listOf(
        MemoryEntity(companionId = 1, content = "喜欢喝美式", category = "喜好", confirmed = true, enabled = true),
    )
    private val insights = listOf(
        SoulInsightEntity(companionId = 1, dimension = "沟通方式", description = "倾向短句"),
    )

    @Test
    fun `stable prompt excludes affinity memories and insights`() {
        val p = PromptAssembler.buildStableSystemPrompt(companion())
        assertTrue(p.contains("你是「小雪」"))
        assertFalse("扮演长文本不能进稳定区", p.contains("她是我的老朋友"))
        assertFalse("好感度不能进稳定区", p.contains("好感度："))
        assertFalse("记忆不能进稳定区", p.contains("喜欢喝美式"))
        assertFalse("画像不能进稳定区", p.contains("倾向短句"))
        assertTrue(p.contains("边界："))
    }

    @Test
    fun `volatile context keeps affinity memories and insights`() {
        val p = PromptAssembler.buildVolatileContext(companion(72), memories, insights)
        assertTrue("扮演长文本应在动态区最前", p.trimStart().startsWith("角色设定资料"))
        assertTrue(p.contains("她是我的老朋友"))
        assertTrue(p.contains("好感度：72/100"))
        assertTrue(p.contains("喜欢喝美式"))
        assertTrue(p.contains("倾向短句"))
        assertFalse("动态区不应重复身份段", p.contains("你是「小雪」"))
    }

    @Test
    fun `portrait and memory are background only`() {
        val single = PromptAssembler.buildVolatileContext(companion(), memories, insights)
        assertTrue("单聊不许复述画像原话", single.contains("不要复述画像原话"))

        val group = PromptAssembler.buildGroupVolatilePrompt(companion(), memories, insights)
        assertTrue("群聊不许泄露记忆", group.contains("不要把记忆内容直接说出口"))
    }

    @Test
    fun `affinity changes only the volatile block`() {
        val stableLow = PromptAssembler.buildStableSystemPrompt(companion(20))
        val stableHigh = PromptAssembler.buildStableSystemPrompt(companion(90))
        val volatileLow = PromptAssembler.buildVolatileContext(companion(20), memories, insights)
        val volatileHigh = PromptAssembler.buildVolatileContext(companion(90), memories, insights)

        assertTrue("稳定区必须逐字一致", stableLow == stableHigh)
        assertTrue("动态区应随好感度变化", volatileLow != volatileHigh)
    }

    @Test
    fun `dsh plan starts with stable system and ends with context when no current`() {
        val plan = DshContext.assemble(
            companion = companion(),
            memories = memories,
            insights = insights,
            relationLocked = false,
            history = emptyList(),
            current = null,
        )
        assertTrue(plan.system == PromptAssembler.buildStableSystemPrompt(companion()))
        assertTrue(plan.messages.first().content == plan.system)
        assertTrue(plan.messages.last().content.startsWith(DshContext.CONTEXT_HEADER.trim()))
    }
}
