package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.companion.PersonaSettings
import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 军师角色定位与角色级能力开关的 Prompt 装配验证。
 *
 * 覆盖三条硬口径：
 * 1. 军师走独立稳定区模板与输出契约，不混入伴侣身份与关系演化字段；
 * 2. `advisorProfile` 只进动态区，改资料不打穿稳定 system 前缀缓存；
 * 3. `moodEnabled` / `relationEnabled` 只门控各自 prompt 块，老角色缺省全部保留。
 */
class AdvisorPromptTest {

    // ---- 测试夹具 ----

    private fun companion(
        personaJson: String = """{"personaKind":"ADVISOR"}""",
        name: String = "军师阿策",
    ): CompanionEntity = CompanionEntity(
        id = 1,
        name = name,
        personalityJson = RelationCodec.write(
            personaJson,
            RelationProfile(RelationKind.BESTIE, "FEMALE", "MALE"),
        ),
    )

    // ---- 稳定区：军师模板与开关 ----

    @Test
    fun `军师稳定区用顾问模板且带场景与语气`() {
        val raw = """
            {
              "personaKind": "ADVISOR",
              "advisorScene": "回 HR",
              "advisorTone": "稳妥",
              "moodEnabled": false,
              "relationEnabled": false
            }
        """.trimIndent()
        val stable = PromptAssembler.buildStableSystemPrompt(companion(raw))
        assertTrue(stable.contains("私人沟通策略顾问（军师）"))
        assertTrue(stable.contains("当前场景：回 HR"))
        assertTrue(stable.contains("建议语气：稳妥"))
        assertTrue(stable.contains("只提供沟通策略与措辞建议"))
        assertFalse("军师不应带伴侣关系档案", stable.contains("关系档案"))
        assertFalse("军师 JSON 契约不输出 relation", stable.contains("\"relation\": null"))
        assertFalse("军师 JSON 契约不输出 mood", stable.contains("\"mood\": null"))
        assertFalse("关闭关系后不注入关系档案说明", stable.contains("当前关系类型"))
    }

    @Test
    fun `陪伴角色关闭情绪或关系时 JSON 契约同步收窄`() {
        val off = """{"moodEnabled":false,"relationEnabled":false}"""
        val stable = PromptAssembler.buildStableSystemPrompt(companion(off))
        assertFalse("关闭情绪后不输出 mood 字段", stable.contains("\"mood\": null"))
        assertFalse("关闭关系后不输出 relation 字段", stable.contains("\"relation\": null"))
        assertFalse("关闭关系后不注入关系档案", stable.contains("关系档案"))

        val on = PromptAssembler.buildStableSystemPrompt(companion("{}"))
        assertTrue("老角色缺省仍输出 relation", on.contains("\"relation\": null"))
        assertTrue("老角色缺省仍输出 mood", on.contains("\"mood\": null"))
    }

    // ---- 动态区：资料与门控 ----

    @Test
    fun `军师背景资料只进动态区且不影响稳定前缀`() {
        val withProfile = """{"personaKind":"ADVISOR","advisorProfile":"简历要点：三年 Android"}"""
        val emptyProfile = """{"personaKind":"ADVISOR"}"""
        val stableA = PromptAssembler.buildStableSystemPrompt(companion(withProfile))
        val stableB = PromptAssembler.buildStableSystemPrompt(companion(emptyProfile))
        assertEquals("改背景资料不能打穿稳定 system 前缀缓存", stableA, stableB)
        assertFalse(stableA.contains("简历要点"))

        val volatile = PromptAssembler.buildVolatileContext(
            companion = companion(withProfile),
            advisorProfile = PersonaSettings.advisorProfileOf(withProfile),
        )
        assertTrue(volatile.contains("我的背景资料"))
        assertTrue(volatile.contains("简历要点：三年 Android"))
    }

    @Test
    fun `关闭情绪或关系时动态区不含对应说明`() {
        val off = """{"moodEnabled":false,"relationEnabled":false}"""
        val volatile = PromptAssembler.buildVolatileContext(
            companion = companion(off),
            moodEnabled = PersonaSettings.moodEnabledOf(off),
            relationEnabled = PersonaSettings.relationEnabledOf(off),
        )
        assertFalse(volatile.contains("【你此刻的状态与分寸】"))
        assertFalse(volatile.contains("relation 字段"))
        assertFalse(volatile.contains("此刻的心情"))

        val on = PromptAssembler.buildVolatileContext(companion("{}"))
        assertTrue(on.contains("【你此刻的状态与分寸】"))
        assertTrue(on.contains("relation 字段"))
    }

    // ---- DSH 入口：附加资料不污染稳定区 ----

    @Test
    fun `dsh assemble 传入军师资料时稳定区与动态区分工不变`() {
        val raw = """{"personaKind":"ADVISOR","advisorProfile":"对方偏好：喜欢直接"}"""
        val c = companion(raw)
        val plan = DshContext.assemble(
            companion = c,
            relationLocked = false,
            history = emptyList(),
            current = null,
            moodEnabled = PersonaSettings.moodEnabledOf(raw),
            relationEnabled = PersonaSettings.relationEnabledOf(raw),
            advisorProfile = PersonaSettings.advisorProfileOf(raw),
        )
        assertEquals(plan.system, PromptAssembler.buildStableSystemPrompt(c))
        assertFalse(plan.system.contains("对方偏好：喜欢直接"))
        assertTrue(plan.messages.last().content.contains("对方偏好：喜欢直接"))
    }
}
