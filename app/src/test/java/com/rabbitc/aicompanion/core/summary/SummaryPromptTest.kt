package com.rabbitc.aicompanion.core.summary

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 滚动摘要只进动态区：不能混进稳定 system，否则摘要一更新就打穿缓存前缀。 */
class SummaryPromptTest {

    private val summary = "用户最近在准备考试，压力很大；你们说好考完一起去看海。"

    private fun companion() = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            "{}",
            RelationProfile(RelationKind.BESTIE, 50, "她是我的老朋友", "FEMALE", "MALE"),
        ),
    )

    @Test
    fun `summary is injected into volatile context only`() {
        val stable = PromptAssembler.buildStableSystemPrompt(companion())
        assertFalse("摘要不能进稳定 system", stable.contains("更早对话的摘要"))
        assertFalse(stable.contains(summary))

        val volatile = PromptAssembler.buildVolatileContext(
            companion(), emptyList(), emptyList(), historySummary = summary,
        )
        assertTrue(volatile.contains("更早对话的摘要"))
        assertTrue(volatile.contains(summary))
    }

    @Test
    fun `dsh plan carries the summary in the dynamic snapshot`() {
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            historySummary = summary,
            history = emptyList(),
            current = null,
        )
        assertFalse(plan.system.contains(summary))
        assertTrue(plan.messages.any { it.content.contains(summary) })
    }

    @Test
    fun `blank summary leaves no empty block`() {
        val volatile = PromptAssembler.buildVolatileContext(companion(), emptyList(), emptyList())
        assertFalse(volatile.contains("更早对话的摘要"))
    }
}
